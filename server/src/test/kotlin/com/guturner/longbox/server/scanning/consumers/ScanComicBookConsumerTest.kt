package com.guturner.longbox.server.scanning.consumers

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.collecting.entities.ComicBookSeries
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.scanning.entities.ComicBookIssueNumber
import com.guturner.longbox.domain.scanning.repositories.ComicBookBarcodeRepository
import com.guturner.longbox.domain.scanning.usecases.ResolveBarcodeUseCase
import com.guturner.longbox.server.collecting.events.ComicBookCollectionEntryEvent
import com.guturner.longbox.server.collecting.events.RecordingEventPublisher
import com.guturner.longbox.server.collecting.persistence.ComicBookCollectionStore
import com.guturner.longbox.server.collecting.persistence.QueuedScan
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ScanComicBookConsumerTest {

    /**
     * Queue-side of the collection store. [queue] is what claimNextDue hands out, in order; every
     * outcome the consumer writes back (resolved, not found, rescheduled) is recorded.
     */
    private class FakeStore : ComicBookCollectionStore {
        data class Resolved(val entryId: UUID, val issueId: Long, val ownedCoverName: String?)
        data class NotFound(val entryId: UUID, val retryAt: Instant)
        data class Rescheduled(val entryId: UUID, val retryAt: Instant, val countAttempt: Boolean)

        val queue = ArrayDeque<QueuedScan>()
        var queuePolls = 0
        /** Number of upcoming claimNextDue calls that throw, as a dropped DB connection would. */
        var failingPolls = 0

        val resolved = mutableListOf<Resolved>()
        val notFound = mutableListOf<NotFound>()
        val rescheduled = mutableListOf<Rescheduled>()

        override suspend fun claimNextDue(now: Instant, maxNotFoundRetries: Int): QueuedScan? {
            queuePolls++
            if (failingPolls > 0) { failingPolls--; error("connection reset") }
            return queue.removeFirstOrNull()
        }
        override suspend fun markResolved(entryId: UUID, issueId: Long, ownedCoverName: String?) { resolved += Resolved(entryId, issueId, ownedCoverName) }
        override suspend fun markNotFound(entryId: UUID, retryAt: Instant) { notFound += NotFound(entryId, retryAt) }
        override suspend fun reschedule(entryId: UUID, retryAt: Instant, countAttempt: Boolean) { rescheduled += Rescheduled(entryId, retryAt, countAttempt) }

        override suspend fun list(userId: UUID): List<ComicBookCollectionEntry> = emptyList()
        override suspend fun find(userId: UUID, entryId: UUID): ComicBookCollectionEntry? = null
        override suspend fun insertPending(userId: UUID, code: String, addedAt: Instant, clientMutationId: String?): Pair<UUID, Boolean> = UUID.randomUUID() to false
        override suspend fun ping(): Boolean = true
        override suspend fun delete(userId: UUID, entryId: UUID): Boolean = false
        override suspend fun countToday(userId: UUID, since: Instant): Int = 0
    }

    /** Metron lookups by full barcode. Unlisted barcodes aren't in the catalog yet; [throwingFor] simulates a client bug. */
    private class FakeBarcodeRepository : ComicBookBarcodeRepository {
        val responses = mutableMapOf<String, Result<ComicBook?>>()
        val throwingFor = mutableSetOf<String>()
        val requested = mutableListOf<String>()

        override suspend fun findComicBookByBarcode(barcode: String): Result<ComicBook?> {
            requested += barcode
            if (barcode in throwingFor) error("unexpected response shape")
            return responses[barcode] ?: Result.Success(null)
        }
    }

    private val fixedNow = Instant.parse("2026-12-04T12:00:00Z")
    private val entryId = UUID.randomUUID()

    private val store = FakeStore()
    private val lookup = FakeBarcodeRepository()
    private val events = RecordingEventPublisher()
    private val consumer = ScanComicBookConsumer(store, ResolveBarcodeUseCase(lookup), events, now = { fixedNow })

    private fun comic(id: Long, variantCovers: List<ComicBookCover> = emptyList()) = ComicBook(
        id = ComicBookId(id),
        publisher = ComicBookPublisher(PublisherId(1), "DC Comics"),
        series = ComicBookSeries(ComicBookSeriesId(1), "Batman", "Batman", 1, 2024),
        issueNumber = ComicBookIssueNumber("1"),
        title = null,
        coverDate = null,
        storeDate = null,
        summary = null,
        coverA = ComicBookCover("Cover A", null, null),
        variantCovers = variantCovers,
        credits = emptyList(),
        storyArcs = emptyList(),
        upc = null,
    )

    private fun pendingScan(code: String = "75960609558200111", attempts: Int = 0, id: UUID = entryId) =
        QueuedScan(id, code, attempts = attempts, state = ComicBookCollectionEntryLifecycleState.PENDING)

    /** Starts the real polling loop in the test's background scope and runs it until it idles. */
    private fun TestScope.startConsumer() {
        consumer.start(backgroundScope)
        testScheduler.runCurrent()
    }

    @Test
    fun testSuccessfulLookupPublishesLookupSucceeded() = runTest {
        // Given
        lookup.responses["75960609558200111"] = Result.Success(comic(42))

        // When
        consumer.process(pendingScan())

        // Then: stored as Cover A, and announced
        assertEquals(listOf(FakeStore.Resolved(entryId, 42, null)), store.resolved)
        assertEquals(1, events.recorded.size)
        val event = assertIs<ComicBookCollectionEntryEvent.LookupSucceeded>(events.recorded[0])
        assertEquals(entryId, event.entryId)
        assertEquals(42L, event.comicId)
        assertEquals(null, event.ownedCoverName)
        assertEquals(fixedNow, event.occurredAt)
    }

    @Test
    fun testVariantCoverIsResolvedThroughCoverAAndRecordsCoverName() = runTest {
        // Given: Metron only lists the Cover A UPC; the variant is named in its variant list
        lookup.responses["75960609558200111"] = Result.Success(
            comic(42, variantCovers = listOf(ComicBookCover("Cover B Jim Lee Variant", null, "75960609558200121"))),
        )

        // When: a Cover B copy is scanned (4th supplement digit = 2)
        consumer.process(pendingScan(code = "75960609558200121"))

        // Then: same issue, with the owned cover remembered
        assertEquals(listOf("75960609558200121", "75960609558200111"), lookup.requested)
        assertEquals(listOf(FakeStore.Resolved(entryId, 42, "Cover B Jim Lee Variant")), store.resolved)
        val event = assertIs<ComicBookCollectionEntryEvent.LookupSucceeded>(events.recorded.single())
        assertEquals("Cover B Jim Lee Variant", event.ownedCoverName)
    }

    @Test
    fun testPermanentlyFailedLookupPublishesLookupFailedPermanent() = runTest {
        // Given: "INVALID" is non-numeric, so it can never parse as a barcode
        val scan = pendingScan(code = "INVALID")

        // When
        consumer.process(scan)

        // Then: parked for ten years without spending a Metron request on it
        assertTrue(lookup.requested.isEmpty())
        assertEquals(listOf(FakeStore.NotFound(entryId, fixedNow.plus(Duration.ofDays(3650)))), store.notFound)
        val event = assertIs<ComicBookCollectionEntryEvent.LookupFailed>(events.recorded.single())
        assertEquals(entryId, event.entryId)
        assertTrue(event.permanent)
    }

    @Test
    fun testRetryableLookupPublishesLookupFailedNotPermanent() = runTest {
        // Given: a new release Metron hasn't added yet
        val scan = pendingScan(attempts = 0)

        // When
        consumer.process(scan)

        // Then: checked again tomorrow
        assertEquals(listOf(FakeStore.NotFound(entryId, fixedNow.plus(Duration.ofDays(1)))), store.notFound)
        val event = assertIs<ComicBookCollectionEntryEvent.LookupFailed>(events.recorded.single())
        assertEquals(entryId, event.entryId)
        assertEquals(1, event.attempts)
        assertFalse(event.permanent)
    }

    @Test
    fun testLookupFailureBecomesPermanentOnFourteenthAttempt() = runTest {
        // Given: thirteen daily checks have already come up empty
        val scan = pendingScan(attempts = 13)

        // When
        consumer.process(scan)

        // Then: two weeks is long enough; give up and show it as failed
        val event = assertIs<ComicBookCollectionEntryEvent.LookupFailed>(events.recorded.single())
        assertEquals(14, event.attempts)
        assertTrue(event.permanent)
    }

    @Test
    fun testLookupFailureIsNotPermanentBeforeFourteenthAttempt() = runTest {
        // Given
        val scan = pendingScan(attempts = 12)

        // When
        consumer.process(scan)

        // Then
        val event = assertIs<ComicBookCollectionEntryEvent.LookupFailed>(events.recorded.single())
        assertEquals(13, event.attempts)
        assertFalse(event.permanent)
    }

    @Test
    fun testRateLimitedReschedulesWithoutCountingAttempt() = runTest {
        // Given
        lookup.responses["75960609558200111"] = Result.Failure(ApplicationError.RateLimited(retryAfterSeconds = 120))

        // When
        consumer.process(pendingScan(attempts = 3))

        // Then: wait as long as Metron asked; being throttled isn't the comic's fault
        assertEquals(listOf(FakeStore.Rescheduled(entryId, fixedNow.plusSeconds(120), countAttempt = false)), store.rescheduled)
        assertTrue(events.recorded.isEmpty(), "Throttling is invisible to the user; the entry just stays pending")
    }

    @Test
    fun testRateLimitedWithoutRetryAfterWaitsOneMinute() = runTest {
        // Given
        lookup.responses["75960609558200111"] = Result.Failure(ApplicationError.RateLimited(retryAfterSeconds = null))

        // When
        consumer.process(pendingScan())

        // Then
        assertEquals(listOf(FakeStore.Rescheduled(entryId, fixedNow.plusSeconds(60), countAttempt = false)), store.rescheduled)
    }

    @Test
    fun testOfflineReschedulesInFiveMinutesWithoutCountingAttempt() = runTest {
        // Given: the server lost its internet connection
        lookup.responses["75960609558200111"] = Result.Failure(ApplicationError.Offline)

        // When
        consumer.process(pendingScan(attempts = 3))

        // Then
        assertEquals(listOf(FakeStore.Rescheduled(entryId, fixedNow.plus(Duration.ofMinutes(5)), countAttempt = false)), store.rescheduled)
        assertTrue(events.recorded.isEmpty())
    }

    @Test
    fun testUnauthorizedDefersForADayWithoutCountingAttempt() = runTest {
        // Given: Metron rejected the server's credentials
        lookup.responses["75960609558200111"] = Result.Failure(ApplicationError.Unauthorized)

        // When
        consumer.process(pendingScan(attempts = 3))

        // Then: no 401 loop, and the scan survives until the admin fixes the credentials
        assertEquals(listOf(FakeStore.Rescheduled(entryId, fixedNow.plus(Duration.ofHours(24)), countAttempt = false)), store.rescheduled)
        assertTrue(store.notFound.isEmpty())
        assertTrue(events.recorded.isEmpty())
    }

    @Test
    fun testUnexpectedErrorBacksOffExponentiallyAndCountsAttempt() = runTest {
        // Given: Metron returning 5xx
        lookup.responses["75960609558200111"] = Result.Failure(ApplicationError.Unexpected("502"))

        // When / Then: 1, 2, 4 … minutes, capped at an hour
        val expectedMinutesByAttempts = mapOf(0 to 1L, 1 to 2L, 2 to 4L, 3 to 8L, 5 to 32L, 6 to 60L, 20 to 60L)
        for ((attempts, minutes) in expectedMinutesByAttempts) {
            store.rescheduled.clear()
            consumer.process(pendingScan(attempts = attempts))
            assertEquals(
                listOf(FakeStore.Rescheduled(entryId, fixedNow.plus(Duration.ofMinutes(minutes)), countAttempt = true)),
                store.rescheduled,
                "After $attempts attempts the backoff must be $minutes min",
            )
        }
        assertTrue(events.recorded.isEmpty())
    }

    @Test
    fun testStartDrainsQueueInOrder() = runTest {
        // Given: a box-scanning session left two scans queued
        val first = UUID.randomUUID()
        val second = UUID.randomUUID()
        lookup.responses["75960609558200111"] = Result.Success(comic(1))
        lookup.responses["75960609558200211"] = Result.Success(comic(2))
        store.queue += pendingScan(code = "75960609558200111", id = first)
        store.queue += pendingScan(code = "75960609558200211", id = second)

        // When
        startConsumer()

        // Then: both resolved, oldest first, then it goes idle
        assertEquals(listOf(first, second), store.resolved.map { it.entryId })
        assertEquals(3, store.queuePolls)
    }

    @Test
    fun testIdleConsumerPollsAgainAfterThirtySeconds() = runTest {
        // Given: nothing queued
        startConsumer()
        assertEquals(1, store.queuePolls)

        // When / Then: not before the idle interval…
        testScheduler.advanceTimeBy(29_999)
        testScheduler.runCurrent()
        assertEquals(1, store.queuePolls)

        // …but as soon as it's up
        testScheduler.advanceTimeBy(1)
        testScheduler.runCurrent()
        assertEquals(2, store.queuePolls)
    }

    @Test
    fun testWakeUpPollsImmediately() = runTest {
        // Given: idling, and then a scan arrives
        startConsumer()
        lookup.responses["75960609558200111"] = Result.Success(comic(42))
        store.queue += pendingScan()

        // When
        consumer.wakeUp()
        testScheduler.runCurrent()

        // Then: resolved without waiting out the idle interval
        assertEquals(listOf(entryId), store.resolved.map { it.entryId })
    }

    @Test
    fun testQueuePollFailureDoesNotStopConsumer() = runTest {
        // Given: the first poll hits a dropped database connection
        store.failingPolls = 1
        store.queue += pendingScan()
        lookup.responses["75960609558200111"] = Result.Success(comic(42))

        // When
        startConsumer()
        assertTrue(store.resolved.isEmpty())
        testScheduler.advanceTimeBy(30_000)
        testScheduler.runCurrent()

        // Then: logged, waited out the idle interval, and carried on
        assertEquals(listOf(entryId), store.resolved.map { it.entryId })
    }

    @Test
    fun testProcessingFailureDoesNotStopConsumer() = runTest {
        // Given: the first scan blows up inside the lookup; the second is fine
        val broken = UUID.randomUUID()
        lookup.throwingFor += "75960609558200111"
        lookup.responses["75960609558200211"] = Result.Success(comic(2))
        store.queue += pendingScan(code = "75960609558200111", id = broken)
        store.queue += pendingScan(code = "75960609558200211")

        // When
        startConsumer()

        // Then: one bad scan can't stall everything queued behind it
        assertEquals(listOf(entryId), store.resolved.map { it.entryId })
    }
}
