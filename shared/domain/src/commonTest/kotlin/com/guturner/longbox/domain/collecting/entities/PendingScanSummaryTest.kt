package com.guturner.longbox.domain.collecting.entities

import com.guturner.longbox.domain.Fixtures
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** FEAT-39: what the Android status bar counts. */
class PendingScanSummaryTest {

    private val comic = Fixtures.comicBook(1, Fixtures.batmanComicBookSeries, "1")

    private fun entry(
        id: String,
        state: ComicBookCollectionEntryLifecycleState,
        comicBook: ComicBook? = null,
        queued: Boolean = false,
    ) = ComicBookCollectionEntry(
        id = ComicBookCollectionEntryId(id),
        scannedBarcode = "75960609558200111",
        state = state,
        comicBook = comicBook,
        ownedCoverName = null,
        addedAtEpochMillis = 0,
        isQueuedOnDevice = queued,
    )

    @Test
    fun testCountsEachKindOfWaitingScan() {
        // Given
        val entries = listOf(
            entry("offline", ComicBookCollectionEntryLifecycleState.PENDING, queued = true),
            entry("processing1", ComicBookCollectionEntryLifecycleState.PENDING),
            entry("processing2", ComicBookCollectionEntryLifecycleState.PENDING),
            entry("failed", ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED),
            entry("resolved", ComicBookCollectionEntryLifecycleState.IN_BOX, comicBook = comic),
            entry("deleted", ComicBookCollectionEntryLifecycleState.DELETED),
        )

        // When
        val summary = PendingScanSummary.of(entries)

        // Then: resolved and deleted entries aren't waiting on anything
        assertEquals(PendingScanSummary(savedOffline = 1, processing = 2, lookupFailed = 1), summary)
        assertEquals(4, summary.total)
        assertFalse(summary.isEmpty)
    }

    @Test
    fun testQueuedOnDeviceCountsAsOfflineWhateverItsState() {
        // Given: still in the outbox, so the server hasn't looked it up yet
        val entries = listOf(entry("a", ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED, queued = true))

        // When / Then
        assertEquals(PendingScanSummary(savedOffline = 1), PendingScanSummary.of(entries))
        assertFalse(entries.single().isFailedLookup)
    }

    @Test
    fun testNothingWaitingIsEmpty() {
        // Given / When
        val summary = PendingScanSummary.of(listOf(entry("a", ComicBookCollectionEntryLifecycleState.IN_STACK, comicBook = comic)))

        // Then
        assertTrue(summary.isEmpty)
        assertEquals(0, summary.total)
        assertTrue(PendingScanSummary.of(emptyList()).isEmpty)
    }

    @Test
    fun testFailedLookupOnlyWithoutAComic() {
        assertTrue(entry("a", ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED).isFailedLookup)
        assertFalse(entry("b", ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED, comicBook = comic).isFailedLookup)
        assertFalse(entry("c", ComicBookCollectionEntryLifecycleState.PENDING).isFailedLookup)
    }
}
