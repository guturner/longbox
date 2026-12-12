package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.MockComicBookCollectionRepository
import com.guturner.longbox.domain.MockUserStoryArcRepository
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** FEAT-46: the server tops up the arcs list as it lists the collection, so a refresh fetches the list too. */
class RefreshComicBookCollectionUseCaseTest {

    private val collection = MockComicBookCollectionRepository()
    private val arcs = MockUserStoryArcRepository()

    @Test
    fun testARefreshFetchesTheArcsListAfterTheCollection() = runTest {
        // When
        val result = RefreshComicBookCollectionUseCase(collection, arcs)()

        // Then
        assertEquals(Result.Success(Unit), result)
        assertEquals(1, arcs.refreshes)
    }

    @Test
    fun testAFailedRefreshLeavesTheArcsListAlone() = runTest {
        // Given
        collection.refreshResult = Result.Failure(ApplicationError.Offline)

        // When
        val result = RefreshComicBookCollectionUseCase(collection, arcs)()

        // Then
        assertEquals(Result.Failure(ApplicationError.Offline), result)
        assertEquals(0, arcs.refreshes)
    }

    @Test
    fun testWithoutAnArcsListOnlyTheCollectionIsFetched() = runTest {
        // When / Then
        assertEquals(Result.Success(Unit), RefreshComicBookCollectionUseCase(collection)())
    }
}
