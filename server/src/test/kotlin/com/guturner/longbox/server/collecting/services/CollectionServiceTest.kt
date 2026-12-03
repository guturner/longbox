package com.guturner.longbox.server.collecting.services

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.scanning.repositories.ComicBookBarcodeRepository
import com.guturner.longbox.domain.scanning.usecases.ResolveBarcodeUseCase
import com.guturner.longbox.server.collecting.events.ComicBookCollectionEntryEvent
import com.guturner.longbox.server.collecting.events.RecordingEventPublisher
import com.guturner.longbox.server.collecting.persistence.ComicBookCollectionStore
import com.guturner.longbox.server.collecting.persistence.QueuedScan
import com.guturner.longbox.server.scanning.consumers.ScanComicBookConsumer
import kotlinx.coroutines.test.runTest
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class CollectionServiceTest {

    private val userId = UUID.randomUUID()

    /** Minimal in-memory CollectionStore — only the operations CollectionService touches. */
    private class FakeStore : ComicBookCollectionStore {
        val rows = mutableMapOf<UUID, ComicBookCollectionEntry>()
        private val codeToId = mutableMapOf<String, UUID>()

        /** Force an entry into LOOKUP_FAILED state so rescan behaviour can be tested. */
        fun setLookupFailed(id: UUID) {
            rows[id] = rows[id]!!.copy(state = ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED)
        }

        override suspend fun insertPending(userId: UUID, code: String, addedAt: Instant, clientMutationId: String?): Pair<UUID, Boolean> {
            val existingId = codeToId[code]
            if (existingId != null) {
                val entry = rows[existingId]!!
                if (entry.state == ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED) {
                    // Mirror the production fix: reset to PENDING so the caller wakes the ScanWorker.
                    rows[existingId] = entry.copy(state = ComicBookCollectionEntryLifecycleState.PENDING)
                    return existingId to false
                }
                rows[existingId] = entry.copy(copyCount = entry.copyCount + 1)
                return existingId to true
            }
            val id = UUID.randomUUID()
            rows[id] = ComicBookCollectionEntry(ComicBookCollectionEntryId(id.toString()), code, ComicBookCollectionEntryLifecycleState.PENDING, null, null, addedAt.toEpochMilli())
            codeToId[code] = id
            return id to false
        }

        override suspend fun find(userId: UUID, entryId: UUID): ComicBookCollectionEntry? = rows[entryId]
        override suspend fun delete(userId: UUID, entryId: UUID): Boolean = rows.remove(entryId) != null
        override suspend fun list(userId: UUID): List<ComicBookCollectionEntry> = rows.values.toList()
        override suspend fun ping(): Boolean = true
        override suspend fun countToday(userId: UUID, since: Instant): Int = 0
        override suspend fun claimNextDue(now: Instant, maxNotFoundRetries: Int): QueuedScan? = null
        override suspend fun markResolved(entryId: UUID, issueId: Long, ownedCoverName: String?) {}
        override suspend fun markNotFound(entryId: UUID, retryAt: Instant) {}
        override suspend fun reschedule(entryId: UUID, retryAt: Instant, countAttempt: Boolean) {}
    }

    private fun buildService(store: FakeStore, events: RecordingEventPublisher): CollectionService {
        val noOpLookup = object : ComicBookBarcodeRepository { override suspend fun findComicBookByBarcode(barcode: String) = Result.Success<ComicBook?>(null) }
        val worker = ScanComicBookConsumer(store, ResolveBarcodeUseCase(noOpLookup), events)
        return CollectionService(store, worker, events)
    }

    @Test
    fun testScanPublishesScannedEvent() = runTest {
        val events = RecordingEventPublisher()
        val service = buildService(FakeStore(), events)

        val result = service.queueAddScan(userId, "759606095582", "00111")

        assertIs<Result.Success<*>>(result)
        assertEquals(1, events.recorded.size)
        val event = assertIs<ComicBookCollectionEntryEvent.Scanned>(events.recorded[0])
        assertEquals("75960609558200111", event.code)
    }

    @Test
    fun testRemovePublishesRemovedEvent() = runTest {
        val events = RecordingEventPublisher()
        val store = FakeStore()
        val service = buildService(store, events)

        // Insert an entry directly so we have an ID to remove.
        val (entryId, _) = store.insertPending(userId, "75960609558200111", Instant.EPOCH, null)
        events.recorded.clear() // ignore the insert; we're testing remove

        val result = service.remove(userId, entryId.toString())

        assertIs<Result.Success<*>>(result)
        assertEquals(1, events.recorded.size)
        val event = assertIs<ComicBookCollectionEntryEvent.Removed>(events.recorded[0])
        assertEquals(entryId, event.entryId)
    }

    @Test
    fun testLookupFailedRescanResetsToQueueAndFiresScannedEvent() = runTest {
        val events = RecordingEventPublisher()
        val store = FakeStore()
        val service = buildService(store, events)

        // First scan: new entry → ScanWorker fails to find it → LOOKUP_FAILED.
        val firstResult = service.queueAddScan(userId, "759606095582", "00111")
        val entryId = UUID.fromString((firstResult as Result.Success).value.id.value)
        store.setLookupFailed(entryId)
        events.recorded.clear()

        // Re-scan the same code: must fire Scanned (not CopyRescanned) so the ScanWorker retries.
        val result = service.queueAddScan(userId, "759606095582", "00111")

        assertIs<Result.Success<*>>(result)
        assertEquals(1, events.recorded.size)
        assertIs<ComicBookCollectionEntryEvent.Scanned>(events.recorded[0])
        assertEquals(ComicBookCollectionEntryLifecycleState.PENDING, store.rows[entryId]?.state)
    }

    @Test
    fun testDuplicateScanPublishesCopyRescannedEvent() = runTest {
        val events = RecordingEventPublisher()
        val store = FakeStore()
        val service = buildService(store, events)

        // First scan: new entry.
        service.queueAddScan(userId, "759606095582", "00111")
        events.recorded.clear()

        // Second scan of the same code: should fire CopyRescanned, not Scanned.
        val result = service.queueAddScan(userId, "759606095582", "00111")

        assertIs<Result.Success<*>>(result)
        assertEquals(1, events.recorded.size)
        val event = assertIs<ComicBookCollectionEntryEvent.CopyRescanned>(events.recorded[0])
        assertEquals(2, event.newCopyCount)
    }
}
