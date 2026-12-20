package com.guturner.longbox.domain.pulling.usecases

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.pulling.constants.PullListMarkKind
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.repositories.PullListRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class PullListCommandUseCasesTest {

    private val calls = mutableListOf<String>()
    private val pullList = object : PullListRepository {
        override fun observePullList(): Flow<List<PullListEntry>> = flowOf(emptyList())

        override suspend fun addToPullList(entry: PullListEntry) {
            calls += "add ${entry.publisherName}"
        }

        override suspend fun removeFromPullList(entry: PullListEntry) {
            calls += "remove ${entry.publisherName}"
        }

        override suspend fun refreshPullList(): Result<Unit> = Result.Success(Unit)

        override suspend fun isComicBookOnPullList(comicBook: ComicBook) = false

        override fun observeThisWeekPickUps(weekStart: CalendarDate): Flow<Set<ComicBookId>> = flowOf(emptySet())

        override suspend fun togglePickedUp(
            weekStart: CalendarDate,
            comicBookId: ComicBookId,
        ) {
            calls += "picked up $weekStart ${comicBookId.value}"
        }

        override fun observeThisWeekSkips(weekStart: CalendarDate): Flow<Set<ComicBookId>> = flowOf(emptySet())

        override suspend fun toggleSkipped(
            weekStart: CalendarDate,
            comicBookId: ComicBookId,
        ) {
            calls += "skipped $weekStart ${comicBookId.value}"
        }
    }

    @Test
    fun testEntriesAreFollowedAndMarksToggled() = runTest {
        // Given
        val dc = PullListEntry.ByPublisher("DC Comics")
        val week = CalendarDate(2024, 10, 2)

        // When
        AddToPullListUseCase(pullList)(dc)
        RemoveFromPullListUseCase(pullList)(dc)
        MarkPullListComicUseCase(pullList)(week, ComicBookId(7), PullListMarkKind.PICKED_UP)
        MarkPullListComicUseCase(pullList)(week, ComicBookId(8), PullListMarkKind.SKIPPED)

        // Then
        assertEquals(listOf("add DC Comics", "remove DC Comics", "picked up 2024-10-02 7", "skipped 2024-10-02 8"), calls)
    }
}
