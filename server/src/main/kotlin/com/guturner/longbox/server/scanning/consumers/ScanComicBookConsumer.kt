package com.guturner.longbox.server.scanning.consumers

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.scanning.results.ComicBookBarcodeParseResult
import com.guturner.longbox.domain.scanning.usecases.ResolveBarcodeUseCase
import com.guturner.longbox.server.collecting.events.ComicBookCollectionEntryEvent
import com.guturner.longbox.server.collecting.events.EntryEventPublisher
import com.guturner.longbox.server.collecting.ports.ComicBookCollectionStore
import com.guturner.longbox.server.collecting.ports.QueuedScan
import com.guturner.longbox.server.collecting.services.ContainerContentsListener
import com.guturner.longbox.server.collecting.services.ScanWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.slf4j.LoggerFactory
import java.time.Duration
import java.time.Instant
import kotlin.math.min

/**
 * Drains the scan queue at Metron's pace. Scanning a longbox can produce 100+ codes in a few
 * minutes; Metron allows 20 requests/minute and a new comic costs ~2 requests (UPC search +
 * issue detail), so scans are accepted instantly and resolved in the background.
 */
class ScanComicBookConsumer(
    private val store: ComicBookCollectionStore,
    private val resolveBarcodeUseCase: ResolveBarcodeUseCase,
    private val events: EntryEventPublisher,
    private val now: () -> Instant = Instant::now,
    /** Told once a comic's title is known, so an unnamed container it's in can rename itself (FEAT-37). */
    private val containerContents: ContainerContentsListener? = null,
) : ScanWorker {
    private val log = LoggerFactory.getLogger(ScanComicBookConsumer::class.java)
    private val wake = Channel<Unit>(Channel.CONFLATED)

    override fun wakeUp() {
        wake.trySend(Unit)
    }

    fun start(scope: CoroutineScope): Job = scope.launch {
        while (isActive) {
            val scan = runCatching { store.claimNextDue(now(), MAX_NOT_FOUND_RETRIES) }
                .onFailure { log.error("Queue poll failed", it) }
                .getOrNull()
            if (scan == null) {
                withTimeoutOrNull(IDLE_POLL.toMillis()) { wake.receive() }
                continue
            }
            runCatching { process(scan) }.onFailure { log.error("Scan {} failed", scan.entryId, it) }
        }
    }

    internal suspend fun process(scan: QueuedScan) {
        val barcode = (ComicBookBarcode.parse(scan.code) as? ComicBookBarcodeParseResult.Valid)?.barcode
        if (barcode == null) {
            store.markNotFound(scan.entryId, now().plus(Duration.ofDays(3650)))
            events.publish(ComicBookCollectionEntryEvent.LookupFailed(scan.entryId, now(), scan.attempts + 1, permanent = true))
            return
        }

        // A barcode the account linked by hand is filed that way, ahead of the catalog that couldn't match it (FIX-93).
        // Not a newsstand code, whose link was for one year's issue of the month (FIX-101).
        store.barcodeLink(scan.userId, barcode.fullBarcode)?.takeUnless { barcode.isPeriodical }?.let { link ->
            store.markResolved(scan.entryId, link.issueId, link.ownedCoverName, linkedByHand = true)
            events.publish(ComicBookCollectionEntryEvent.LookupSucceeded(scan.entryId, now(), link.issueId, link.ownedCoverName))
            containerContents?.entryChanged(scan.entryId)
            return
        }

        when (val result = resolveBarcodeUseCase(barcode)) {
            is Result.Success -> {
                val resolved = result.value
                if (resolved != null) {
                    store.markResolved(scan.entryId, resolved.comicBook.id.value, resolved.ownedCoverName)
                    events.publish(ComicBookCollectionEntryEvent.LookupSucceeded(scan.entryId, now(), resolved.comicBook.id.value, resolved.ownedCoverName))
                    // Its title is known now, so it counts toward the name of the container it was scanned into.
                    containerContents?.entryChanged(scan.entryId)
                } else {
                    // New releases often reach Metron a few days after street date; keep checking daily.
                    store.markNotFound(scan.entryId, now().plus(NOT_FOUND_RECHECK))
                    val permanent = scan.attempts + 1 >= MAX_NOT_FOUND_RETRIES
                    events.publish(ComicBookCollectionEntryEvent.LookupFailed(scan.entryId, now(), scan.attempts + 1, permanent))
                }
            }

            is Result.Failure -> when (val error = result.error) {
                is ApplicationError.RateLimited ->
                    store.reschedule(scan.entryId, now().plusSeconds(error.retryAfterSeconds ?: 60), countAttempt = false)

                is ApplicationError.Offline ->
                    // Network/timeout: don't burn an attempt — retry once the connection is back.
                    store.reschedule(scan.entryId, now().plus(OFFLINE_RECHECK), countAttempt = false)

                is ApplicationError.Unauthorized -> {
                    // Metron rejected our credentials, and its client now sends nothing until a restart loads fixed
                    // ones. Defer for a long interval, so the entry is picked up again after that restart.
                    log.error("Metron credentials rejected; deferring entry {} for {}h", scan.entryId, CREDENTIAL_RECHECK.toHours())
                    store.reschedule(scan.entryId, now().plus(CREDENTIAL_RECHECK), countAttempt = false)
                }

                else -> {
                    // 5xx or other unexpected errors: exponential backoff, count the attempt.
                    val backoffMinutes = min(60L, 1L shl min(scan.attempts, 6))
                    store.reschedule(scan.entryId, now().plus(Duration.ofMinutes(backoffMinutes)), countAttempt = true)
                }
            }
        }
    }

    private companion object {
        val IDLE_POLL: Duration = Duration.ofSeconds(30)
        val NOT_FOUND_RECHECK: Duration = Duration.ofDays(1)
        val OFFLINE_RECHECK: Duration = Duration.ofMinutes(5)
        val CREDENTIAL_RECHECK: Duration = Duration.ofHours(24)
        const val MAX_NOT_FOUND_RETRIES = 14
    }
}
