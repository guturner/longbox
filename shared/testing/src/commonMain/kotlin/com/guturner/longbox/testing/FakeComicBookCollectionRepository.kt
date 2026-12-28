package com.guturner.longbox.testing

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.scanning.repositories.ComicBookScanRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * Behaves like the offline-first collection repository: [entries] is observable and can be swapped
 * mid-test, and scans are queued as pending entries — on the device by default, as while roaming.
 * Kept by the rules [ComicBookCollectionRepositoryContract] holds both this and the real one to.
 */
class FakeComicBookCollectionRepository(initial: List<ComicBookCollectionEntry> = emptyList()) :
    ComicBookCollectionRepository,
    ComicBookScanRepository {
    val entries = MutableStateFlow(initial)

    var refreshCount = 0
    var refreshError: ApplicationError? = null
    var refreshGate: CompletableDeferred<Unit>? = null

    /** Changes the server has made that this device hasn't fetched yet. */
    private val unfetched = mutableListOf<(ComicBookCollectionEntry) -> ComicBookCollectionEntry>()

    /** Changes the entry [id] on the server; [entries] show it once the collection is refreshed, as in the app. */
    fun changeOnServer(
        id: ComicBookCollectionEntryId,
        change: (ComicBookCollectionEntry) -> ComicBookCollectionEntry,
    ) {
        unfetched += { if (it.id == id) change(it) else it }
    }

    /** The container [id] is shown in, or null when it's in none or not in the collection. */
    fun containerOf(id: ComicBookCollectionEntryId): ContainerId? = entries.value.firstOrNull { it.id == id }?.containerId

    /** What removing any entry fails with; [removalErrors] fails particular ones. */
    var removeError: ApplicationError? = null
    val removalErrors = mutableMapOf<ComicBookCollectionEntryId, ApplicationError>()

    /** The scans queued through this repository, oldest first. */
    val scans = mutableListOf<ComicBookCollectionEntry>()
    private var scansQueued = 0

    /** True: queued in the device outbox (roaming). False: sent straight to the server (at home). */
    var queueOnDevice = true
    var queueError: ApplicationError? = null

    override fun observeComicBookCollectionEntries(): Flow<List<ComicBookCollectionEntry>> = entries
    override suspend fun refreshComicBookCollection(): Result<Unit> {
        refreshCount++
        refreshGate?.await()
        refreshError?.let { return Result.Failure(it) }
        entries.update { shown -> shown.map { unfetched.fold(it) { entry, change -> change(entry) } } }
        unfetched.clear()
        return Result.Success(Unit)
    }
    override suspend fun removeComicBookCollectionEntry(id: ComicBookCollectionEntryId): Result<Unit> {
        (removalErrors[id] ?: removeError)?.let { return Result.Failure(it) }
        entries.update { shown -> shown.filterNot { it.id == id } }
        return Result.Success(Unit)
    }
    override suspend fun queueComicBookScan(
        barcode: ComicBookBarcode,
        targetContainerId: ContainerId?,
    ): Result<ComicBookCollectionEntry> {
        queueError?.let { return Result.Failure(it) }
        val entry = ComicBookCollectionEntry(
            id = ComicBookCollectionEntryId("$SCAN_ID_PREFIX${++scansQueued}"),
            scannedBarcode = barcode.fullBarcode,
            state = ComicBookCollectionEntryLifecycleState.PENDING,
            comicBook = null,
            ownedCoverName = null,
            addedAtEpochMillis = 0,
            isQueuedOnDevice = queueOnDevice,
            containerId = targetContainerId,
        )
        scans += entry
        entries.update { it.withScan(entry, barcode) }
        return Result.Success(entry)
    }

    private companion object {
        const val SCAN_ID_PREFIX = "local-"
    }
}

/**
 * This collection once [scan] of [barcode] is added to it, for the fakes of it: another copy of a comic the server
 * already has, rather than another entry. Not a periodical barcode, which doesn't say which issue it is (FIX-101).
 */
fun List<ComicBookCollectionEntry>.withScan(
    scan: ComicBookCollectionEntry,
    barcode: ComicBookBarcode,
): List<ComicBookCollectionEntry> {
    val owned = firstOrNull { it.scannedBarcode == scan.scannedBarcode && !it.isQueuedOnDevice }?.takeUnless { barcode.isPeriodical }
        ?: return this + scan
    return map { if (it.id == owned.id) it.copy(copyCount = it.copyCount + 1, containerId = it.containerId ?: scan.containerId) else it }
}
