package com.guturner.longbox.server.collecting.services

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.scanning.constants.ComicBookBarcodeError
import com.guturner.longbox.domain.scanning.repositories.ComicBookBarcodeRepository
import com.guturner.longbox.domain.scanning.usecases.ResolveBarcodeUseCase
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.server.collecting.events.ComicBookCollectionEntryEvent
import com.guturner.longbox.server.collecting.events.RecordingEventPublisher
import com.guturner.longbox.server.collecting.persistence.ComicBookCollectionStore
import com.guturner.longbox.server.collecting.persistence.QueuedScan
import com.guturner.longbox.server.scanning.consumers.ScanComicBookConsumer
import com.guturner.longbox.server.sorting.persistence.ContainerStore
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CollectionServiceTest {

    private val userId = UUID.randomUUID()
    private val otherUserId = UUID.randomUUID()
    private val now = Instant.parse("2026-12-04T12:00:00Z")

    /**
     * In-memory CollectionStore scoped by user, like the JDBC store's `where user_id = ?`.
     * Records inserts and the rate-limit query so tests can check what the service passed through.
     */
    private class FakeStore : ComicBookCollectionStore {
        data class Insert(val userId: UUID, val code: String, val addedAt: Instant, val clientMutationId: String?)

        val rows = mutableMapOf<UUID, ComicBookCollectionEntry>()
        private val owners = mutableMapOf<UUID, UUID>()
        private val idsByUserAndCode = mutableMapOf<Pair<UUID, String>, UUID>()

        val inserts = mutableListOf<Insert>()
        var scansToday = 0
        val countTodaySince = mutableListOf<Instant>()
        var queuePolls = 0
        /** Simulates the row vanishing between insert and read-back (e.g. a concurrent delete). */
        var loseRowsAfterInsert = false

        /** Force an entry into LOOKUP_FAILED state so rescan behaviour can be tested. */
        fun setLookupFailed(id: UUID) {
            rows[id] = rows[id]!!.copy(state = ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED)
        }

        override suspend fun insertPending(userId: UUID, code: String, addedAt: Instant, clientMutationId: String?): Pair<UUID, Boolean> {
            inserts += Insert(userId, code, addedAt, clientMutationId)
            val existingId = idsByUserAndCode[userId to code]
            if (existingId != null) {
                val entry = rows[existingId]!!
                if (entry.state == ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED) {
                    // Mirror the production behaviour: reset to PENDING so the caller wakes the consumer.
                    rows[existingId] = entry.copy(state = ComicBookCollectionEntryLifecycleState.PENDING)
                    return existingId to false
                }
                rows[existingId] = entry.copy(copyCount = entry.copyCount + 1)
                return existingId to true
            }
            val id = UUID.randomUUID()
            rows[id] = ComicBookCollectionEntry(ComicBookCollectionEntryId(id.toString()), code, ComicBookCollectionEntryLifecycleState.PENDING, null, null, addedAt.toEpochMilli())
            owners[id] = userId
            idsByUserAndCode[userId to code] = id
            return id to false
        }

        override suspend fun find(userId: UUID, entryId: UUID): ComicBookCollectionEntry? =
            if (loseRowsAfterInsert || owners[entryId] != userId) null else rows[entryId]
        override suspend fun delete(userId: UUID, entryId: UUID): Boolean {
            if (owners[entryId] != userId) return false
            owners.remove(entryId)
            return rows.remove(entryId) != null
        }
        override suspend fun list(userId: UUID): List<ComicBookCollectionEntry> =
            rows.filterKeys { owners[it] == userId }.values.toList()
        override suspend fun countToday(userId: UUID, since: Instant): Int { countTodaySince += since; return scansToday }
        override suspend fun claimNextDue(now: Instant, maxNotFoundRetries: Int): QueuedScan? { queuePolls++; return null }
        override suspend fun ping(): Boolean = true
        override suspend fun markResolved(entryId: UUID, issueId: Long, ownedCoverName: String?) {}
        override suspend fun markNotFound(entryId: UUID, retryAt: Instant) {}
        override suspend fun reschedule(entryId: UUID, retryAt: Instant, countAttempt: Boolean) {}
    }

    /** Records container assignments; everything else is out of scope for CollectionService. */
    private class FakeContainerStore : ContainerStore {
        val moves = mutableListOf<Triple<UUID, UUID, UUID>>()

        override suspend fun moveEntry(userId: UUID, entryId: UUID, containerId: UUID): ComicBookCollectionEntry? {
            moves += Triple(userId, entryId, containerId)
            return null
        }
        override suspend fun list(userId: UUID): List<Container> = error("not needed")
        override suspend fun find(userId: UUID, containerId: UUID): Container? = error("not needed")
        override suspend fun insert(userId: UUID, containerId: UUID, name: String, kind: ContainerKind): Container = error("not needed")
        override suspend fun rename(userId: UUID, containerId: UUID, newName: String): Container? = error("not needed")
        override suspend fun updateLabel(userId: UUID, containerId: UUID, label: ContainerLabel?): Container? = error("not needed")
        override suspend fun reorder(userId: UUID, containerIds: List<UUID>) = error("not needed")
        override suspend fun reorderEntries(userId: UUID, containerId: UUID?, entryIds: List<UUID>) = error("not needed")
        override suspend fun delete(userId: UUID, containerId: UUID): Boolean = error("not needed")
        override suspend fun removeFromContainer(userId: UUID, entryId: UUID): ComicBookCollectionEntry? = error("not needed")
    }

    private val store = FakeStore()
    private val containerStore = FakeContainerStore()
    private val events = RecordingEventPublisher()
    private val noOpLookup = object : ComicBookBarcodeRepository { override suspend fun findComicBookByBarcode(barcode: String) = Result.Success<ComicBook?>(null) }
    private val consumer = ScanComicBookConsumer(store, ResolveBarcodeUseCase(noOpLookup), events, now = { now })

    private fun buildService(containerStore: ContainerStore? = null) =
        CollectionService(store, consumer, events, now = { now }, containerStore = containerStore)

    /** Starts the real consumer loop; it polls once, then idles until woken or IDLE_POLL passes. */
    private fun TestScope.startConsumer() {
        consumer.start(backgroundScope)
        testScheduler.runCurrent()
    }

    @Test
    fun testScanPublishesScannedEvent() = runTest {
        // Given
        val service = buildService()

        // When
        val result = service.queueAddScan(userId, "759606095582", "00111")

        // Then: a pending entry, announced once, stamped with the server clock
        val entry = assertIs<Result.Success<ComicBookCollectionEntry>>(result).value
        assertEquals("75960609558200111", entry.scannedBarcode)
        assertEquals(ComicBookCollectionEntryLifecycleState.PENDING, entry.state)
        assertEquals(1, events.recorded.size)
        val event = assertIs<ComicBookCollectionEntryEvent.Scanned>(events.recorded[0])
        assertEquals("75960609558200111", event.code)
        assertEquals(UUID.fromString(entry.id.value), event.entryId)
        assertEquals(now, event.occurredAt)
    }

    @Test
    fun testScanStoresNormalizedBarcode() = runTest {
        // Given: an EAN-13 with a leading 0 and scanner punctuation — the same comic as 759606095582
        val service = buildService()

        // When
        service.queueAddScan(userId, "0-75960-60955-82", " 00111 ")

        // Then: stored as the canonical 17 digits, so it matches the same comic scanned cleanly
        assertEquals("75960609558200111", store.inserts.single().code)
    }

    @Test
    fun testScanWithoutAddOnStoresMainCodeOnly() = runTest {
        // Given: an older book with no 5-digit supplement
        val service = buildService()

        // When
        val result = service.queueAddScan(userId, "759606095582", null)

        // Then
        assertIs<Result.Success<*>>(result)
        assertEquals("759606095582", store.inserts.single().code)
    }

    @Test
    fun testInvalidBarcodeIsRejectedWithoutTouchingStore() = runTest {
        // Given: a misread — the check digit doesn't match
        val service = buildService()

        // When
        val result = service.queueAddScan(userId, "759606095583", "00111")

        // Then: never trust the client — rejected before anything is stored or announced
        assertEquals(Result.Failure(ApplicationError.InvalidBarcode(ComicBookBarcodeError.INVALID_CHECK_DIGIT)), result)
        assertTrue(store.inserts.isEmpty())
        assertTrue(events.recorded.isEmpty())
    }

    @Test
    fun testMalformedAddOnIsRejected() = runTest {
        // Given
        val service = buildService()

        // When: a 3-digit add-on is neither a comic supplement nor a periodical code
        val result = service.queueAddScan(userId, "759606095582", "001")

        // Then
        assertEquals(Result.Failure(ApplicationError.InvalidBarcode(ComicBookBarcodeError.INVALID_SUPPLEMENT)), result)
        assertTrue(store.inserts.isEmpty())
    }

    @Test
    fun testDailyScanLimitReturnsRateLimited() = runTest {
        // Given: 2,000 scans in the last 24 hours
        store.scansToday = 2_000
        val service = buildService()

        // When
        val result = service.queueAddScan(userId, "759606095582", "00111")

        // Then
        assertEquals(Result.Failure(ApplicationError.RateLimited(retryAfterSeconds = 3_600)), result)
        assertTrue(store.inserts.isEmpty())
        assertTrue(events.recorded.isEmpty())
    }

    @Test
    fun testScanJustUnderDailyLimitIsAccepted() = runTest {
        // Given
        store.scansToday = 1_999
        val service = buildService()

        // When
        val result = service.queueAddScan(userId, "759606095582", "00111")

        // Then
        assertIs<Result.Success<*>>(result)
    }

    @Test
    fun testDailyLimitCountsTheLast24Hours() = runTest {
        // Given
        val service = buildService()

        // When
        service.queueAddScan(userId, "759606095582", "00111")

        // Then: a rolling window, not "since midnight"
        assertEquals(listOf(now.minus(Duration.ofDays(1))), store.countTodaySince)
    }

    @Test
    fun testClientMutationIdIsPassedToStore() = runTest {
        // Given: the offline outbox's idempotency key
        val service = buildService()
        val clientMutationId = "3f1c2a4e-9b7d-4e2a-8c1f-0d5e6a7b8c9d"

        // When
        service.queueAddScan(userId, "759606095582", "00111", clientMutationId = clientMutationId)

        // Then
        assertEquals(clientMutationId, store.inserts.single().clientMutationId)
    }

    @Test
    fun testOverlongClientMutationIdIsRejected() = runTest {
        // Given
        val service = buildService()

        // When
        val result = service.queueAddScan(userId, "759606095582", "00111", clientMutationId = "a".repeat(65))

        // Then
        assertEquals(Result.Failure(ApplicationError.Unexpected("bad clientMutationId")), result)
        assertTrue(store.inserts.isEmpty())
    }

    @Test
    fun testClientMutationIdWithUnsafeCharactersIsRejected() = runTest {
        // Given
        val service = buildService()

        // When / Then: only letters, digits and dashes
        for (bad in listOf("abc_def", "abc def", "abc';--", "abc/def")) {
            val result = service.queueAddScan(userId, "759606095582", "00111", clientMutationId = bad)
            assertEquals(Result.Failure(ApplicationError.Unexpected("bad clientMutationId")), result, "\"$bad\" must be rejected")
        }
        assertTrue(store.inserts.isEmpty())
    }

    @Test
    fun testClientMutationIdOfMaximumLengthIsAccepted() = runTest {
        // Given
        val service = buildService()

        // When
        val result = service.queueAddScan(userId, "759606095582", "00111", clientMutationId = "a".repeat(64))

        // Then
        assertIs<Result.Success<*>>(result)
    }

    @Test
    fun testScannedAtIsKeptWhenPlausible() = runTest {
        // Given: scanned in the shop two hours ago, synced when the phone got home
        val service = buildService()
        val scannedAt = now.minus(Duration.ofHours(2))

        // When
        service.queueAddScan(userId, "759606095582", "00111", scannedAtEpochMillis = scannedAt.toEpochMilli())

        // Then
        assertEquals(scannedAt, store.inserts.single().addedAt)
    }

    @Test
    fun testScannedAtWithSmallClockDriftIsKept() = runTest {
        // Given: the phone's clock runs four minutes fast
        val service = buildService()
        val scannedAt = now.plus(Duration.ofMinutes(4))

        // When
        service.queueAddScan(userId, "759606095582", "00111", scannedAtEpochMillis = scannedAt.toEpochMilli())

        // Then
        assertEquals(scannedAt, store.inserts.single().addedAt)
    }

    @Test
    fun testScannedAtInTheFutureFallsBackToNow() = runTest {
        // Given: more than five minutes ahead of the server
        val service = buildService()

        // When
        service.queueAddScan(userId, "759606095582", "00111", scannedAtEpochMillis = now.plus(Duration.ofMinutes(10)).toEpochMilli())

        // Then
        assertEquals(now, store.inserts.single().addedAt)
    }

    @Test
    fun testScannedAtOlderThanAYearFallsBackToNow() = runTest {
        // Given: a clock reset to the epoch, or a year-old outbox
        val service = buildService()

        // When
        service.queueAddScan(userId, "759606095582", "00111", scannedAtEpochMillis = now.minus(Duration.ofDays(366)).toEpochMilli())

        // Then
        assertEquals(now, store.inserts.single().addedAt)
    }

    @Test
    fun testMissingScannedAtUsesNow() = runTest {
        // Given
        val service = buildService()

        // When
        service.queueAddScan(userId, "759606095582", "00111")

        // Then
        assertEquals(now, store.inserts.single().addedAt)
    }

    @Test
    fun testDuplicateScanPublishesCopyRescannedEvent() = runTest {
        // Given: the comic is already in the collection
        val service = buildService()
        service.queueAddScan(userId, "759606095582", "00111")
        events.recorded.clear()

        // When: a second copy is scanned
        val result = service.queueAddScan(userId, "759606095582", "00111")

        // Then: CopyRescanned, not Scanned
        val entry = assertIs<Result.Success<ComicBookCollectionEntry>>(result).value
        assertEquals(2, entry.copyCount)
        assertEquals(1, events.recorded.size)
        val event = assertIs<ComicBookCollectionEntryEvent.CopyRescanned>(events.recorded[0])
        assertEquals(2, event.newCopyCount)
    }

    @Test
    fun testLookupFailedRescanResetsToQueueAndFiresScannedEvent() = runTest {
        // Given: first scan → the consumer couldn't find it → LOOKUP_FAILED
        val service = buildService()
        val firstResult = service.queueAddScan(userId, "759606095582", "00111")
        val entryId = UUID.fromString(assertIs<Result.Success<ComicBookCollectionEntry>>(firstResult).value.id.value)
        store.setLookupFailed(entryId)
        events.recorded.clear()

        // When: the same code is scanned again
        val result = service.queueAddScan(userId, "759606095582", "00111")

        // Then: Scanned (not CopyRescanned), so the consumer retries the lookup
        assertIs<Result.Success<*>>(result)
        assertEquals(1, events.recorded.size)
        assertIs<ComicBookCollectionEntryEvent.Scanned>(events.recorded[0])
        assertEquals(ComicBookCollectionEntryLifecycleState.PENDING, store.rows[entryId]?.state)
    }

    @Test
    fun testSameCodeFromAnotherUserIsANewEntry() = runTest {
        // Given: someone else owns this comic
        val service = buildService()
        service.queueAddScan(otherUserId, "759606095582", "00111")
        events.recorded.clear()

        // When
        val result = service.queueAddScan(userId, "759606095582", "00111")

        // Then: not counted as another copy of their entry
        assertEquals(1, assertIs<Result.Success<ComicBookCollectionEntry>>(result).value.copyCount)
        assertIs<ComicBookCollectionEntryEvent.Scanned>(events.recorded.single())
    }

    @Test
    fun testScanFailsWhenEntryCannotBeReadBack() = runTest {
        // Given
        store.loseRowsAfterInsert = true
        val service = buildService()

        // When
        val result = service.queueAddScan(userId, "759606095582", "00111")

        // Then
        assertEquals(Result.Failure(ApplicationError.Unexpected("insert failed")), result)
    }

    @Test
    fun testNewScanWakesConsumerImmediately() = runTest {
        // Given: the consumer has drained the queue and is idling
        startConsumer()
        assertEquals(1, store.queuePolls)
        val service = buildService()

        // When
        service.queueAddScan(userId, "759606095582", "00111")
        testScheduler.runCurrent()

        // Then: it polls again right away instead of waiting out the 30s idle timeout
        assertEquals(2, store.queuePolls)
    }

    @Test
    fun testCopyRescanDoesNotWakeConsumer() = runTest {
        // Given: an already-resolved comic, and an idle consumer
        val service = buildService()
        service.queueAddScan(userId, "759606095582", "00111")
        startConsumer()
        val pollsBefore = store.queuePolls

        // When: another copy is scanned
        service.queueAddScan(userId, "759606095582", "00111")
        testScheduler.runCurrent()

        // Then: nothing new to look up in Metron
        assertEquals(pollsBefore, store.queuePolls)
    }

    @Test
    fun testRejectedScanDoesNotWakeConsumer() = runTest {
        // Given
        startConsumer()
        val service = buildService()

        // When
        service.queueAddScan(userId, "759606095583", "00111")
        testScheduler.runCurrent()

        // Then
        assertEquals(1, store.queuePolls)
    }

    @Test
    fun testTargetContainerAssignsNewEntry() = runTest {
        // Given: scanning straight into a box
        val service = buildService(containerStore)
        val containerId = UUID.randomUUID()

        // When
        val result = service.queueAddScan(userId, "759606095582", "00111", targetContainerId = containerId.toString())

        // Then: moved for this user, so the store's ownership check applies
        val entryId = UUID.fromString(assertIs<Result.Success<ComicBookCollectionEntry>>(result).value.id.value)
        assertEquals(listOf(Triple(userId, entryId, containerId)), containerStore.moves)
    }

    @Test
    fun testTargetContainerIsIgnoredForCopyRescan() = runTest {
        // Given: the comic is already filed somewhere
        val service = buildService(containerStore)
        service.queueAddScan(userId, "759606095582", "00111")

        // When: another copy is scanned while a different box is selected
        service.queueAddScan(userId, "759606095582", "00111", targetContainerId = UUID.randomUUID().toString())

        // Then: the existing entry isn't moved out of its box
        assertTrue(containerStore.moves.isEmpty())
    }

    @Test
    fun testMalformedTargetContainerStillAddsScan() = runTest {
        // Given
        val service = buildService(containerStore)

        // When
        val result = service.queueAddScan(userId, "759606095582", "00111", targetContainerId = "not-a-uuid")

        // Then: best-effort — the scan lands unsorted rather than being lost
        assertIs<Result.Success<*>>(result)
        assertTrue(containerStore.moves.isEmpty())
    }

    @Test
    fun testTargetContainerWithoutContainerStoreStillAddsScan() = runTest {
        // Given
        val service = buildService(containerStore = null)

        // When
        val result = service.queueAddScan(userId, "759606095582", "00111", targetContainerId = UUID.randomUUID().toString())

        // Then
        assertIs<Result.Success<*>>(result)
    }

    @Test
    fun testRemovePublishesRemovedEvent() = runTest {
        // Given
        val service = buildService()
        val (entryId, _) = store.insertPending(userId, "75960609558200111", Instant.EPOCH, null)

        // When
        val result = service.remove(userId, entryId.toString())

        // Then
        assertIs<Result.Success<*>>(result)
        assertTrue(store.rows.isEmpty())
        assertEquals(1, events.recorded.size)
        val event = assertIs<ComicBookCollectionEntryEvent.Removed>(events.recorded[0])
        assertEquals(entryId, event.entryId)
        assertEquals(now, event.occurredAt)
    }

    @Test
    fun testRemoveMissingEntryReturnsNotFound() = runTest {
        // Given
        val service = buildService()

        // When
        val result = service.remove(userId, UUID.randomUUID().toString())

        // Then
        assertEquals(Result.Failure(ApplicationError.NotFound), result)
        assertTrue(events.recorded.isEmpty())
    }

    @Test
    fun testRemoveMalformedIdReturnsNotFound() = runTest {
        // Given
        val service = buildService()

        // When
        val result = service.remove(userId, "not-a-uuid")

        // Then: NotFound, not a 500 from UUID parsing
        assertEquals(Result.Failure(ApplicationError.NotFound), result)
        assertTrue(events.recorded.isEmpty())
    }

    @Test
    fun testRemoveCannotDeleteAnotherUsersEntry() = runTest {
        // Given: an entry owned by someone else
        val service = buildService()
        val (entryId, _) = store.insertPending(otherUserId, "75960609558200111", Instant.EPOCH, null)

        // When
        val result = service.remove(userId, entryId.toString())

        // Then: indistinguishable from a missing entry, and still there for its owner
        assertEquals(Result.Failure(ApplicationError.NotFound), result)
        assertTrue(entryId in store.rows)
        assertTrue(events.recorded.isEmpty())
    }

    @Test
    fun testListReturnsOnlyCallersEntries() = runTest {
        // Given
        val service = buildService()
        service.queueAddScan(userId, "759606095582", "00111")
        service.queueAddScan(otherUserId, "759606095582", "00211")

        // When
        val entries = service.list(userId)

        // Then
        assertEquals(listOf("75960609558200111"), entries.map { it.scannedBarcode })
    }
}
