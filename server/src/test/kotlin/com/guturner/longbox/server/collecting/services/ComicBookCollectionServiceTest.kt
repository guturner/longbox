package com.guturner.longbox.server.collecting.services

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookAlias
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.collecting.entities.IssueDetails
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.collecting.usecases.EnrichComicBooksUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookBarcodeError
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.scanning.usecases.ResolveBarcodeUseCase
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.server.Fixtures
import com.guturner.longbox.server.MockComicBookBarcodeRepository
import com.guturner.longbox.server.MockComicBookCatalogRepository
import com.guturner.longbox.server.MockComicBookCollectionStore
import com.guturner.longbox.server.MockContainerStore
import com.guturner.longbox.server.MockIssueDetailsRepository
import com.guturner.longbox.server.MockUserStoryArcStore
import com.guturner.longbox.server.RecordingEventPublisher
import com.guturner.longbox.server.collecting.events.ComicBookCollectionEntryEvent
import com.guturner.longbox.server.scanning.consumers.ScanComicBookConsumer
import com.guturner.longbox.server.sorting.persistence.ContainerStore
import com.guturner.longbox.server.sorting.services.ContainerAutoNamer
import com.guturner.longbox.server.tagging.services.UserStoryArcService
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

class ComicBookCollectionServiceTest {

    private val userId = UUID.randomUUID()
    private val otherUserId = UUID.randomUUID()
    private val now = Instant.parse("2026-12-04T12:00:00Z")

    private val store = MockComicBookCollectionStore()
    private val containerStore = MockContainerStore()
    private val events = RecordingEventPublisher()
    private val noOpLookup = MockComicBookBarcodeRepository()
    private val consumer = ScanComicBookConsumer(store, ResolveBarcodeUseCase(noOpLookup), events, now = { now })

    private val catalog = MockComicBookCatalogRepository()

    private fun buildService(containerStore: ContainerStore? = null) =
        ComicBookCollectionService(store, consumer, events, now = { now }, containerAssigner = containerStore, catalog = catalog)

    /** A scan the catalog couldn't match, so its owner can link it by hand (FIX-93). */
    private suspend fun givenFailedScan(code: String = "75960609558200121"): UUID {
        val (id, _) = store.insertPending(userId, code, now, clientMutationId = null)
        store.rows[id] = store.rows.getValue(id).copy(state = ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED)
        return id
    }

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
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Invalid clientMutationId.")), result)
        assertTrue(store.inserts.isEmpty())
    }

    @Test
    fun testClientMutationIdWithUnsafeCharactersIsRejected() = runTest {
        // Given
        val service = buildService()

        // When / Then: only letters, digits and dashes
        for (bad in listOf("abc_def", "abc def", "abc';--", "abc/def")) {
            val result = service.queueAddScan(userId, "759606095582", "00111", clientMutationId = bad)
            assertEquals(Result.Failure(ApplicationError.InvalidInput("Invalid clientMutationId.")), result, "\"$bad\" must be rejected")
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
    fun testNewsstandCodeScannedTwiceIsTwoEntries() = runTest {
        // Given: a February Conan the Barbarian, 071486024989 02 (FIX-101)
        val service = buildService()
        val first = assertIs<Result.Success<ComicBookCollectionEntry>>(service.queueAddScan(userId, "071486024989", "02")).value
        events.recorded.clear()

        // When: another February Conan, which may be another year's
        val second = assertIs<Result.Success<ComicBookCollectionEntry>>(service.queueAddScan(userId, "071486024989", "02")).value

        // Then: its own entry, not a second copy of the first
        assertTrue(first.id != second.id)
        assertEquals(listOf(1, 1), listOf(first, second).map { store.find(userId, UUID.fromString(it.id.value))!!.copyCount })
        assertIs<ComicBookCollectionEntryEvent.Scanned>(events.recorded.single())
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
    fun testScanIntoABoxWithRoomIsFiledThere() = runTest {
        // Given
        val service = buildService(containerStore)
        val box = containerStore.givenContainer(userId, "Short Box 1", ContainerKind.SHORT_BOX)
        containerStore.givenEntriesIn(box, 149)

        // When
        val result = service.queueAddScan(userId, "759606095582", "00111", targetContainerId = box.id.value)

        // Then
        val entryId = UUID.fromString(assertIs<Result.Success<ComicBookCollectionEntry>>(result).value.id.value)
        assertEquals(box.id, containerStore.entries[entryId]?.containerId)
        assertTrue(containerStore.overflows.isEmpty())
    }

    @Test
    fun testScanIntoAFullBoxGoesToOverflow() = runTest {
        // Given: the box filled up on another device while this scan waited in the outbox
        val service = buildService(containerStore)
        val box = containerStore.givenContainer(userId, "Short Box 1", ContainerKind.SHORT_BOX)
        containerStore.givenEntriesIn(box, 150)

        // When
        val result = service.queueAddScan(userId, "759606095582", "00111", targetContainerId = box.id.value)

        // Then: the scan is kept, filed in the Overflow box rather than lost or overfilling the box
        val entryId = UUID.fromString(assertIs<Result.Success<ComicBookCollectionEntry>>(result).value.id.value)
        assertEquals(listOf(userId to entryId), containerStore.overflows)
        assertEquals("Overflow", containerStore.entries[entryId]?.containerName)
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

    @Test
    fun testRemovingAComicRenamesTheUnnamedBoxItWasIn() = runTest {
        // Given: an unnamed box of Batman … Suicide Squad (FEAT-37)
        val box = containerStore.insert(userId, UUID.randomUUID(), "BATMA-SUISQ", ContainerKind.SHORT_BOX, autoNamed = true)
        suspend fun file(
            title: String,
            code: String,
        ): UUID {
            val id = store.insertPending(userId, code, Instant.EPOCH, null).first
            val comic = Fixtures.comicBook(title.length.toLong()).let {
                it.copy(series = it.series.copy(id = ComicBookSeriesId(title.length.toLong()), name = title, sortName = title))
            }
            val entry = store.rows.getValue(id).copy(comicBook = comic, containerId = box.id, state = ComicBookCollectionEntryLifecycleState.IN_BOX)
            store.rows[id] = entry
            containerStore.entries[id] = entry
            return id
        }
        val batman = file("Batman", "75960609558200111")
        file("Suicide Squad", "76194134192400111")
        val service = ComicBookCollectionService(
            store,
            consumer,
            events,
            now = { now },
            containerAssigner = containerStore,
            containerContents = ContainerAutoNamer(containerStore) { store.list(it) },
        )

        // When
        val result = service.remove(userId, batman.toString())

        // Then: named from what's left
        assertEquals(Result.Success(Unit), result)
        assertEquals("SUISQ", containerStore.containers.getValue(UUID.fromString(box.id.value)).name)
    }

    @Test
    fun testTheListTakesKnownSummariesAndArcsWithoutAskingProviders() = runTest {
        // Given: ComicVine already knows issue 42 (FEAT-45); issue 43 hasn't been looked up; a scan is still pending
        val comicVine = MockIssueDetailsRepository(IntegrationId.COMICVINE)
        val metron = MockIssueDetailsRepository(IntegrationId.METRON, catalogsOwn = true)
        val arc = StoryArcRef(StoryArcId(61292, IntegrationId.COMICVINE), "DC K.O.")
        comicVine.known[ComicBookId(42)] = IssueDetails("From ComicVine.", listOf(arc))
        val enrich = EnrichComicBooksUseCase(listOf(comicVine, metron), listOf(comicVine, metron))
        val service = ComicBookCollectionService(store, consumer, events, enrichComicBooks = enrich)
        val (first, _) = store.insertPending(userId, "761941385480", now, clientMutationId = null)
        val (second, _) = store.insertPending(userId, "761941385497", now, clientMutationId = null)
        store.insertPending(userId, "761941385503", now, clientMutationId = null)
        store.rows[first] = store.rows.getValue(first).copy(comicBook = Fixtures.comicBook(42))
        store.rows[second] = store.rows.getValue(second).copy(comicBook = Fixtures.comicBook(43).copy(summary = "From Metron."))

        // When
        val entries = service.list(userId)

        // Then
        assertEquals(listOf("From ComicVine.", "From Metron.", null), entries.map { it.comicBook?.summary })
        assertEquals(listOf(arc), entries[0].comicBook?.storyArcs)
        assertEquals(emptyList(), comicVine.lookedUp)
    }

    @Test
    fun testTheListPutsItsComicsArcsOnTheUsersArcsList() = runTest {
        // Given: ComicVine knows issue 42's arc, and the user took Metron's Absolute Power off their list (FEAT-46)
        val comicVine = MockIssueDetailsRepository(IntegrationId.COMICVINE)
        val metron = MockIssueDetailsRepository(IntegrationId.METRON, catalogsOwn = true)
        val dcKo = StoryArcRef(StoryArcId(61292, IntegrationId.COMICVINE), "DC K.O.")
        val absolutePower = StoryArcRef(StoryArcId(500), "Absolute Power")
        comicVine.known[ComicBookId(42)] = IssueDetails(storyArcs = listOf(dcKo))
        val arcStore = MockUserStoryArcStore()
        arcStore.dismissed += userId to absolutePower.id
        val service = ComicBookCollectionService(
            store,
            consumer,
            events,
            enrichComicBooks = EnrichComicBooksUseCase(listOf(metron), listOf(comicVine, metron)),
            userStoryArcs = UserStoryArcService(arcStore),
        )
        val (first, _) = store.insertPending(userId, "761941385480", now, clientMutationId = null)
        val (second, _) = store.insertPending(userId, "761941385497", now, clientMutationId = null)
        store.rows[first] = store.rows.getValue(first).copy(comicBook = Fixtures.comicBook(42))
        store.rows[second] = store.rows.getValue(second).copy(comicBook = Fixtures.comicBook(43).copy(storyArcs = listOf(absolutePower)))

        // When
        service.list(userId)
        service.list(userId)

        // Then: added once, under the catalog's name, and the one taken off stays off
        assertEquals(listOf(UserStoryArcDraft("DC K.O.", catalogId = dcKo.id)), arcStore.list(userId).map { it.draft })
        assertEquals(listOf(listOf(dcKo, absolutePower), listOf(dcKo, absolutePower)), arcStore.addedCatalogArcs.map { it.second })
    }

    @Test
    fun testTheListStillAnswersWhenTheArcsListCantBeTopped() = runTest {
        // Given
        val arcStore = MockUserStoryArcStore().apply { failure = IllegalStateException("database down") }
        val service = ComicBookCollectionService(store, consumer, events, userStoryArcs = UserStoryArcService(arcStore))
        val (id, _) = store.insertPending(userId, "761941385480", now, clientMutationId = null)
        val absolutePower = StoryArcRef(StoryArcId(500), "Absolute Power")
        store.rows[id] = store.rows.getValue(id).copy(comicBook = Fixtures.comicBook(42).copy(storyArcs = listOf(absolutePower)))

        // When
        val entries = service.list(userId)

        // Then
        assertEquals(1, entries.size)
    }

    @Test
    fun testLinkByHandFilesTheScanAndAnnouncesIt() = runTest {
        // Given: Metron lists the issue, but with a typo in its barcode
        val entryId = givenFailedScan()
        catalog.comicBooks += Fixtures.comicBook(42, variantCovers = listOf(ComicBookCover("Cover B", null, "75960609558200121")))
        val service = buildService()

        // When
        val result = service.linkByHand(userId, entryId.toString(), comicId = 42)

        // Then: filed by hand under the cover the barcode names, keeping the barcode as scanned
        val entry = assertIs<Result.Success<ComicBookCollectionEntry>>(result).value
        assertTrue(entry.isLinkedByHand)
        assertEquals("75960609558200121", entry.scannedBarcode)
        assertEquals(listOf(MockComicBookCollectionStore.Resolved(entryId, 42, "Cover B", linkedByHand = true)), store.resolved)
        val event = assertIs<ComicBookCollectionEntryEvent.LookupSucceeded>(events.recorded.single())
        assertEquals(entryId, event.entryId)
        assertEquals(42L, event.comicId)
        assertEquals("Cover B", event.ownedCoverName)
    }

    @Test
    fun testLinkByHandANewsstandCopyFilesOnlyIt() = runTest {
        // Given: two February Conans Metron can't tell apart (FIX-101)
        val service = buildService()
        val ids =
            List(2) { UUID.fromString(assertIs<Result.Success<ComicBookCollectionEntry>>(service.queueAddScan(userId, "071486024989", "02")).value.id.value) }
        ids.forEach { store.rows[it] = store.rows.getValue(it).copy(state = ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED) }
        catalog.comicBooks += Fixtures.comicBook(131)

        // When: the first is linked to #131
        service.linkByHand(userId, ids[0].toString(), comicId = 131)

        // Then: only it is filed, and no link is kept for the code
        assertEquals(listOf(MockComicBookCollectionStore.Resolved(ids[0], 131, null, linkedByHand = true)), store.resolved)
        assertTrue(store.barcodeLinks.isEmpty())

        // When: it's unlinked again
        service.linkByHand(userId, ids[1].toString(), comicId = 131)
        service.unlinkByHand(userId, ids[0].toString())

        // Then: the other stays linked
        assertFalse(store.find(userId, ids[0])!!.isLinkedByHand)
        assertTrue(store.find(userId, ids[1])!!.isLinkedByHand)
    }

    @Test
    fun testLinkByHandAComicTheCatalogMatchedIsRejected() = runTest {
        // Given
        val entryId = givenFailedScan()
        store.rows[entryId] = store.rows.getValue(entryId).copy(comicBook = Fixtures.comicBook(7))
        catalog.comicBooks += Fixtures.comicBook(42)

        // When
        val result = buildService().linkByHand(userId, entryId.toString(), comicId = 42)

        // Then
        assertIs<ApplicationError.InvalidInput>(assertIs<Result.Failure>(result).error)
        assertTrue(store.resolved.isEmpty())
    }

    @Test
    fun testLinkByHandToAnUnknownComicReturnsNotFound() = runTest {
        // Given
        val entryId = givenFailedScan()

        // When
        val result = buildService().linkByHand(userId, entryId.toString(), comicId = 42)

        // Then
        assertEquals(ApplicationError.NotFound, assertIs<Result.Failure>(result).error)
        assertTrue(store.barcodeLinks.isEmpty())
    }

    @Test
    fun testLinkByHandAnotherUsersEntryReturnsNotFound() = runTest {
        // Given
        val entryId = givenFailedScan()
        catalog.comicBooks += Fixtures.comicBook(42)

        // When
        val result = buildService().linkByHand(otherUserId, entryId.toString(), comicId = 42)

        // Then
        assertEquals(ApplicationError.NotFound, assertIs<Result.Failure>(result).error)
        assertTrue(store.barcodeLinks.isEmpty())
    }

    @Test
    fun testLinkByHandMalformedIdReturnsNotFound() = runTest {
        // When
        val result = buildService().linkByHand(userId, "not-a-uuid", comicId = 42)

        // Then
        assertEquals(ApplicationError.NotFound, assertIs<Result.Failure>(result).error)
    }

    @Test
    fun testLinkByHandWithoutACatalogIsUnexpected() = runTest {
        // Given
        val entryId = givenFailedScan()
        val service = ComicBookCollectionService(store, consumer, events, now = { now })

        // When
        val result = service.linkByHand(userId, entryId.toString(), comicId = 42)

        // Then
        assertIs<ApplicationError.Unexpected>(assertIs<Result.Failure>(result).error)
    }

    @Test
    fun testUnlinkByHandRequeuesTheScanAndWakesTheConsumer() = runTest {
        // Given
        startConsumer()
        val entryId = givenFailedScan()
        catalog.comicBooks += Fixtures.comicBook(42)
        val service = buildService()
        service.linkByHand(userId, entryId.toString(), comicId = 42)

        // When
        val result = service.unlinkByHand(userId, entryId.toString())
        testScheduler.runCurrent()

        // Then
        val entry = assertIs<Result.Success<ComicBookCollectionEntry>>(result).value
        assertFalse(entry.isLinkedByHand)
        assertEquals(ComicBookCollectionEntryLifecycleState.PENDING, entry.state)
        assertTrue(store.barcodeLinks.isEmpty())
        assertEquals(2, store.queuePolls, "the scan is looked up again straight away")
    }

    @Test
    fun testUnlinkByHandAnotherUsersEntryReturnsNotFound() = runTest {
        // Given
        val entryId = givenFailedScan()

        // When
        val result = buildService().unlinkByHand(otherUserId, entryId.toString())

        // Then
        assertEquals(ApplicationError.NotFound, assertIs<Result.Failure>(result).error)
    }

    @Test
    fun testUnlinkByHandMalformedIdReturnsNotFound() = runTest {
        // When
        val result = buildService().unlinkByHand(userId, "nope")

        // Then
        assertEquals(ApplicationError.NotFound, assertIs<Result.Failure>(result).error)
    }

    /** A copy of the catalog's comic [comicId] in the user's collection. */
    private suspend fun givenCopy(
        comicId: Long,
        code: String = "761941385480",
        owner: UUID = userId,
    ): UUID {
        val (id, _) = store.insertPending(owner, code, now, clientMutationId = null)
        store.rows[id] = store.rows.getValue(id).copy(state = ComicBookCollectionEntryLifecycleState.IN_STACK, comicBook = Fixtures.comicBook(comicId))
        return id
    }

    /** Records which comics it was told changed. */
    private class RecordingContents : ContainerContentsListener {
        val changed = mutableListOf<UUID>()

        override suspend fun containerOf(
            userId: UUID,
            entryId: UUID,
        ): UUID? = null

        override suspend fun contentsChanged(
            userId: UUID,
            containerId: UUID?,
        ) = Unit

        override suspend fun entryChanged(entryId: UUID) {
            changed += entryId
        }
    }

    @Test
    fun testSaveAliasSavesItTrimmedForEveryCopy() = runTest {
        // Given: two copies of issue 42 (a Cover A and a variant), and a third of another issue
        val first = givenCopy(42, "761941385480")
        val second = givenCopy(42, "761941385497")
        givenCopy(43, "761941385503")
        val contents = RecordingContents()
        val service = ComicBookCollectionService(store, consumer, events, containerContents = contents)

        // When
        val result = service.saveAlias(userId, "42", ComicBookAlias("  Detective ", " 0.5 "))

        // Then: on both copies, whose containers may need a new name for their new order
        assertEquals(Result.Success(ComicBookAlias("Detective", "0.5")), result)
        assertEquals(ComicBookAlias("Detective", "0.5"), store.aliases[userId to 42L])
        assertEquals(listOf(ComicBookAlias("Detective", "0.5")), store.copiesOf(userId, 42).map { it.alias }.distinct())
        assertEquals(setOf(first, second), contents.changed.toSet())
    }

    @Test
    fun testSaveAliasTheSameAsTheCatalogsTakesItOff() = runTest {
        // Given
        givenCopy(42)
        store.aliases[userId to 42L] = ComicBookAlias("Detective")

        // When: the fixture's own title and number
        val result = buildService().saveAlias(userId, "42", ComicBookAlias("Batman", "1"))

        // Then
        assertEquals(Result.Success(ComicBookAlias.NONE), result)
        assertFalse((userId to 42L) in store.aliases)
    }

    @Test
    fun testSaveAliasTooLongIsRefused() = runTest {
        // Given
        givenCopy(42)

        // When
        val result = buildService().saveAlias(userId, "42", ComicBookAlias(issueNumber = "1".repeat(21)))

        // Then
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Issue number aliases are up to 20 characters.")), result)
        assertTrue(store.aliases.isEmpty())
    }

    @Test
    fun testSaveAliasForAComicNotInTheCollectionReturnsNotFound() = runTest {
        // Given: only another user has a copy
        givenCopy(42, owner = otherUserId)

        // When
        val result = buildService().saveAlias(userId, "42", ComicBookAlias("Detective"))

        // Then
        assertEquals(Result.Failure(ApplicationError.NotFound), result)
        assertTrue(store.aliases.isEmpty())
    }

    @Test
    fun testSaveAliasMalformedIdReturnsNotFound() = runTest {
        // When
        val result = buildService().saveAlias(userId, "not-a-number", ComicBookAlias("Detective"))

        // Then
        assertEquals(Result.Failure(ApplicationError.NotFound), result)
    }
}
