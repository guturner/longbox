package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.Fixtures
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.PendingScanSummary
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.testing.FakeComicBookCollectionRepository
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** FEAT-39: the Android status bar's pending scan count, and its Remove All action. */
class PendingScansUseCasesTest {

    private val collection = FakeComicBookCollectionRepository()
    private val observe = ObservePendingScansUseCase(collection)
    private val removeFailed = RemoveFailedLookupsUseCase(collection)

    private fun entry(
        id: String,
        state: ComicBookCollectionEntryLifecycleState,
        queued: Boolean = false,
        resolved: Boolean = false,
    ) = ComicBookCollectionEntry(
        id = ComicBookCollectionEntryId(id),
        scannedBarcode = "75960609558200111",
        state = state,
        comicBook = if (resolved) Fixtures.comicBook(1, Fixtures.batmanComicBookSeries, "1") else null,
        ownedCoverName = null,
        addedAtEpochMillis = 0,
        isQueuedOnDevice = queued,
    )

    private fun ids() = collection.entries.value.map { it.id.value }

    @Test
    fun testEmitsOnlyWhenTheSummaryChanges() = runTest {
        // Given
        collection.entries.value = listOf(entry("p", ComicBookCollectionEntryLifecycleState.PENDING))
        val seen = mutableListOf<PendingScanSummary>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { observe().take(3).toList(seen) }

        // When: an unrelated resolved comic arrives (no change), then the lookup fails, then it's removed
        collection.entries.value += entry("r", ComicBookCollectionEntryLifecycleState.IN_BOX, resolved = true)
        collection.entries.value = listOf(entry("p", ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED))
        collection.entries.value = emptyList()
        job.join()

        // Then
        assertEquals(
            listOf(PendingScanSummary(processing = 1), PendingScanSummary(lookupFailed = 1), PendingScanSummary()),
            seen,
        )
    }

    @Test
    fun testRemoveAllRemovesOnlyFailedLookups() = runTest {
        // Given
        collection.entries.value = listOf(
            entry("failed1", ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED),
            entry("processing", ComicBookCollectionEntryLifecycleState.PENDING),
            entry("offline", ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED, queued = true),
            entry("failed2", ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED),
            entry("resolved", ComicBookCollectionEntryLifecycleState.IN_STACK, resolved = true),
        )

        // When
        val result = removeFailed()

        // Then
        assertEquals(Result.Success(2), result)
        assertEquals(listOf("processing", "offline", "resolved"), ids())
    }

    @Test
    fun testRemoveAllWithNothingToRemove() = runTest {
        // Given
        collection.entries.value = listOf(entry("processing", ComicBookCollectionEntryLifecycleState.PENDING))

        // When / Then
        assertEquals(Result.Success(0), removeFailed())
        assertEquals(listOf("processing"), ids())
    }

    @Test
    fun testRemoveAllKeepsGoingPastAFailedRemoval() = runTest {
        // Given: the first one can't be removed right now
        collection.entries.value = listOf(
            entry("stuck", ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED),
            entry("failed", ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED),
        )
        collection.removalErrors[ComicBookCollectionEntryId("stuck")] = ApplicationError.Offline

        // When
        val result = removeFailed()

        // Then
        assertEquals(Result.Success(1), result)
        assertEquals(listOf("stuck"), ids())
    }

    @Test
    fun testRemoveAllReportsTheErrorWhenNothingCouldBeRemoved() = runTest {
        // Given
        collection.entries.value = listOf(entry("stuck", ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED))
        collection.removalErrors[ComicBookCollectionEntryId("stuck")] = ApplicationError.Offline

        // When / Then
        assertEquals(Result.Failure(ApplicationError.Offline), removeFailed())
    }
}
