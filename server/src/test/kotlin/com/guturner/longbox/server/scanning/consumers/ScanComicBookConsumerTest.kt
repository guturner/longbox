package com.guturner.longbox.server.scanning.consumers

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.collecting.entities.ComicBookSeries
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.scanning.entities.ComicBookIssueNumber
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.scanning.repositories.ComicBookBarcodeRepository
import com.guturner.longbox.domain.scanning.usecases.ResolveBarcodeUseCase
import com.guturner.longbox.server.collecting.events.ComicBookCollectionEntryEvent
import com.guturner.longbox.server.collecting.events.RecordingEventPublisher
import com.guturner.longbox.server.collecting.persistence.ComicBookCollectionStore
import com.guturner.longbox.server.collecting.persistence.QueuedScan
import kotlinx.coroutines.test.runTest
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ScanComicBookConsumerTest {

    private class FakeStore : ComicBookCollectionStore {
        override suspend fun list(userId: UUID): List<ComicBookCollectionEntry> = emptyList()
        override suspend fun find(userId: UUID, entryId: UUID): ComicBookCollectionEntry? = null
        override suspend fun insertPending(userId: UUID, code: String, addedAt: Instant, clientMutationId: String?): Pair<UUID, Boolean> = UUID.randomUUID() to false
        override suspend fun ping(): Boolean = true
        override suspend fun delete(userId: UUID, entryId: UUID): Boolean = false
        override suspend fun countToday(userId: UUID, since: Instant): Int = 0
        override suspend fun claimNextDue(now: Instant, maxNotFoundRetries: Int): QueuedScan? = null
        override suspend fun markResolved(entryId: UUID, issueId: Long, ownedCoverName: String?) {}
        override suspend fun markNotFound(entryId: UUID, retryAt: Instant) {}
        override suspend fun reschedule(entryId: UUID, retryAt: Instant, countAttempt: Boolean) {}
    }

    private val fixedNow = Instant.EPOCH
    private val entryId = UUID.randomUUID()

    private fun comic(id: Long) = ComicBook(
        id = ComicBookId(id),
        publisher = ComicBookPublisher(PublisherId(1), "DC Comics"),
        series = ComicBookSeries(ComicBookSeriesId(1), "Batman", "Batman", 1, 2024),
        issueNumber = ComicBookIssueNumber("1"),
        title = null,
        coverDate = null,
        storeDate = null,
        summary = null,
        coverA = ComicBookCover("Cover A", null, null),
        variantCovers = emptyList(),
        credits = emptyList(),
        storyArcs = emptyList(),
        upc = null,
    )

    private fun lookup(result: Result<ComicBook?>) = object : ComicBookBarcodeRepository {
        override suspend fun findComicBookByBarcode(barcode: String) = result
    }

    private fun scanComicBookConsumer(lookup: ComicBookBarcodeRepository, events: RecordingEventPublisher) =
        ScanComicBookConsumer(FakeStore(), ResolveBarcodeUseCase(lookup), events, now = { fixedNow })

    @Test
    fun testSuccessfulLookupPublishesLookupSucceeded() = runTest {
        val events = RecordingEventPublisher()
        val w = scanComicBookConsumer(lookup(Result.Success(comic(42))), events)
        val scan = QueuedScan(entryId, "75960609558200111", attempts = 0, state = ComicBookCollectionEntryLifecycleState.PENDING)

        w.process(scan)

        assertEquals(1, events.recorded.size)
        val event = assertIs<ComicBookCollectionEntryEvent.LookupSucceeded>(events.recorded[0])
        assertEquals(entryId, event.entryId)
        assertEquals(42L, event.comicId)
    }

    @Test
    fun testPermanentlyFailedLookupPublishesLookupFailedPermanent() = runTest {
        val events = RecordingEventPublisher()
        val w = scanComicBookConsumer(lookup(Result.Success(null)), events)
        // "INVALID" is non-numeric — parse() returns BarcodeParseResult.Invalid.
        val scan = QueuedScan(entryId, "INVALID", attempts = 0, state = ComicBookCollectionEntryLifecycleState.PENDING)

        w.process(scan)

        assertEquals(1, events.recorded.size)
        val event = assertIs<ComicBookCollectionEntryEvent.LookupFailed>(events.recorded[0])
        assertEquals(entryId, event.entryId)
        assertTrue(event.permanent)
    }

    @Test
    fun testRetryableLookupPublishesLookupFailedNotPermanent() = runTest {
        val events = RecordingEventPublisher()
        val w = scanComicBookConsumer(lookup(Result.Success(null)), events)
        val scan = QueuedScan(entryId, "75960609558200111", attempts = 0, state = ComicBookCollectionEntryLifecycleState.PENDING)

        w.process(scan)

        assertEquals(1, events.recorded.size)
        val event = assertIs<ComicBookCollectionEntryEvent.LookupFailed>(events.recorded[0])
        assertEquals(entryId, event.entryId)
        assertEquals(1, event.attempts)
        assertFalse(event.permanent)
    }
}
