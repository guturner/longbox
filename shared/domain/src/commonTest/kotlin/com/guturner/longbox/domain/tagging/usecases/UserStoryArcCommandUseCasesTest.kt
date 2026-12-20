package com.guturner.longbox.domain.tagging.usecases

import com.guturner.longbox.domain.MockUserStoryArcRepository
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.constants.UserStoryArcSortField
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort
import com.guturner.longbox.domain.tagging.repositories.UserStoryArcRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class UserStoryArcCommandUseCasesTest {

    private val calls = mutableListOf<String>()
    private val arcs = object : UserStoryArcRepository by MockUserStoryArcRepository() {
        override suspend fun deleteArc(id: UserStoryArcId): Result<Unit> {
            calls += "delete ${id.value}"
            return Result.Success(Unit)
        }

        override suspend fun saveSort(sort: UserStoryArcSort): Result<Unit> {
            calls += "sort ${sort.field} ${sort.ascending}"
            return Result.Success(Unit)
        }
    }

    @Test
    fun testArcsAreDeletedAndTheListSorted() = runTest {
        // When
        DeleteUserStoryArcUseCase(arcs)(UserStoryArcId("arc-1"))
        SortUserStoryArcsUseCase(arcs)(UserStoryArcSort(UserStoryArcSortField.ALIAS, ascending = false))

        // Then
        assertEquals(listOf("delete arc-1", "sort ALIAS false"), calls)
    }
}
