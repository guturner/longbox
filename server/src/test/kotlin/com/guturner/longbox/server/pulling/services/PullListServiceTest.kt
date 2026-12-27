package com.guturner.longbox.server.pulling.services

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.pulling.constants.PullListMarkKind
import com.guturner.longbox.domain.pulling.entities.PullList
import com.guturner.longbox.domain.pulling.entities.PullListChange
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.PullListMark
import com.guturner.longbox.domain.pulling.entities.SeriesExclusion
import com.guturner.longbox.domain.pulling.entities.key
import com.guturner.longbox.server.FakePullListStore
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class PullListServiceTest {

    private val store = FakePullListStore()
    private val service = PullListService(store) { LocalDate.of(2024, 10, 9) }
    private val userId = UUID.randomUUID()

    private val dc = PullListEntry.ByPublisher("DC Comics")
    private val saga = PullListEntry.BySeries(ComicBookSeriesId(500), "Saga (2012)", "Image", fromIssue = "55")

    @Test
    fun testMarksOlderThanEightWeeksAreDropped() = runTest {
        // Given
        val old = PullListMark(CalendarDate.parse("2024-08-07")!!, ComicBookId(1), PullListMarkKind.SKIPPED)
        val oldestKept = PullListMark(CalendarDate.parse("2024-08-14")!!, ComicBookId(2), PullListMarkKind.SKIPPED)

        // When
        val result = service.applyChanges(userId, listOf(PullListChange.Mark(old, true), PullListChange.Mark(oldestKept, true)))

        // Then
        assertEquals(listOf(oldestKept), assertIs<Result.Success<PullList>>(result).value.marks)
    }

    @Test
    fun testTooManyChangesAreRefused() = runTest {
        // When
        val result = service.applyChanges(userId, List(PullList.MAX_CHANGES + 1) { PullListChange.AddEntry(dc) })

        // Then
        assertIs<ApplicationError.InvalidInput>(assertIs<Result.Failure>(result).error)
        assertEquals(PullList(), store.load(userId))
    }

    @Test
    fun testInvalidChangesAreRefusedWholesale() = runTest {
        // Given
        val invalid = listOf(
            PullListChange.AddEntry(PullListEntry.ByPublisher(" ")),
            PullListChange.RemoveEntry(PullListEntry.ByPublisher("x".repeat(PullList.MAX_NAME_LENGTH + 1))),
            PullListChange.AddEntry(
                dc.copy(
                    excludedSeries = List(PullList.MAX_EXCLUDED_SERIES + 1) {
                        SeriesExclusion(ComicBookSeriesId(it.toLong()), "Title")
                    },
                ),
            ),
            PullListChange.AddEntry(dc.copy(excludedSeries = listOf(SeriesExclusion(ComicBookSeriesId(1), "")))),
            PullListChange.AddEntry(saga.copy(seriesName = "")),
            PullListChange.AddEntry(saga.copy(publisherName = "")),
            PullListChange.AddEntry(saga.copy(toIssue = "1".repeat(PullList.MAX_ISSUE_NUMBER_LENGTH + 1))),
            PullListChange.AddEntry(saga.copy(fromIssue = "12", toIssue = "5")),
            PullListChange.Mark(PullListMark(CalendarDate.parse("2024-10-02")!!, ComicBookId(0), PullListMarkKind.PICKED_UP), marked = true),
        )

        // When / Then: each one, even after a valid change, fails the whole batch
        for (change in invalid) {
            val result = service.applyChanges(userId, listOf(PullListChange.AddEntry(dc), change))
            assertIs<ApplicationError.InvalidInput>(assertIs<Result.Failure>(result).error, "$change")
        }
        assertEquals(PullList(), store.load(userId))
    }

    @Test
    fun testStoreFailuresAreReported() = runTest {
        // Given
        store.failure = IllegalStateException("database down")

        // Then
        assertIs<ApplicationError.Unexpected>(assertIs<Result.Failure>(service.pullList(userId)).error)
        assertIs<ApplicationError.Unexpected>(assertIs<Result.Failure>(service.applyChanges(userId, listOf(PullListChange.AddEntry(dc)))).error)
    }
}
