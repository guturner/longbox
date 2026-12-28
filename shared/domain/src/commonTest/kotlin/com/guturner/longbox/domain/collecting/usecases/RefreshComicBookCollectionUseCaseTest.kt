package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.testing.FakeComicBookCollectionRepository
import com.guturner.longbox.testing.FakeUserStoryArcRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** FEAT-46: the server tops up the arcs list as it lists the collection, so a refresh fetches the list too. */
class RefreshComicBookCollectionUseCaseTest {

    private val collection = FakeComicBookCollectionRepository()
    private val arcs = FakeUserStoryArcRepository()

    @Test
    fun testARefreshFetchesTheArcsListAfterTheCollection() = runTest {
        // When
        val result = RefreshComicBookCollectionUseCase(collection, arcs)()

        // Then
        assertEquals(Result.Success(Unit), result)
        assertEquals(1, arcs.refreshCount)
    }

    @Test
    fun testAFailedRefreshLeavesTheArcsListAlone() = runTest {
        // Given
        collection.refreshError = ApplicationError.Offline

        // When
        val result = RefreshComicBookCollectionUseCase(collection, arcs)()

        // Then
        assertEquals(Result.Failure(ApplicationError.Offline), result)
        assertEquals(0, arcs.refreshCount)
    }

    @Test
    fun testWithoutAnArcsListOnlyTheCollectionIsFetched() = runTest {
        // When / Then
        assertEquals(Result.Success(Unit), RefreshComicBookCollectionUseCase(collection)())
    }
}
