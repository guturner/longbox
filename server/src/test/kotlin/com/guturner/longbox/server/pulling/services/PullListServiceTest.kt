package com.guturner.longbox.server.pulling.services

import com.guturner.longbox.contract.pulling.dtos.PullListChangeDto
import com.guturner.longbox.contract.pulling.dtos.PullListEntryDto
import com.guturner.longbox.contract.pulling.dtos.PullListMarkDto
import com.guturner.longbox.contract.pulling.dtos.PullListMarkKind
import com.guturner.longbox.contract.pulling.dtos.PullListResponse
import com.guturner.longbox.contract.pulling.dtos.SeriesExclusionDto
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.server.MockPullListStore
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PullListServiceTest {

    private val store = MockPullListStore()
    private val service = PullListService(store) { LocalDate.of(2024, 10, 9) }
    private val userId = UUID.randomUUID()

    private val dc = PullListEntryDto.Publisher("DC Comics")
    private val saga = PullListEntryDto.Series(500, "Saga (2012)", "Image", fromIssue = "55")

    @Test
    fun testANewAccountHasAnEmptyPullList() = runTest {
        // When
        val result = service.pullList(userId)

        // Then
        assertEquals(Result.Success(PullListResponse()), result)
    }

    @Test
    fun testChangesAreAppliedInOrderAndTheResultReturned() = runTest {
        // Given
        val dcWithoutBatman = dc.copy(excludedSeries = listOf(SeriesExclusionDto(10, "Batman (2016)")))
        val mark = PullListMarkDto("2024-10-02", 7, PullListMarkKind.PICKED_UP)

        // When: DC is replaced by DC-without-Batman, and the mark set then cleared
        val result = service.applyChanges(
            userId,
            listOf(
                PullListChangeDto.AddEntry(dc),
                PullListChangeDto.AddEntry(saga),
                PullListChangeDto.AddEntry(dcWithoutBatman),
                PullListChangeDto.Mark(mark, marked = true),
                PullListChangeDto.Mark(mark.copy(kind = PullListMarkKind.SKIPPED), marked = true),
                PullListChangeDto.Mark(mark, marked = false),
            ),
        )

        // Then
        val pullList = assertIs<Result.Success<PullListResponse>>(result).value
        assertEquals(listOf<PullListEntryDto>(dcWithoutBatman, saga), pullList.entries)
        assertEquals(listOf(mark.copy(kind = PullListMarkKind.SKIPPED)), pullList.marks)
        assertEquals(Result.Success(pullList), service.pullList(userId))
    }

    @Test
    fun testMarksOlderThanEightWeeksAreDropped() = runTest {
        // Given
        val old = PullListMarkDto("2024-08-07", 1, PullListMarkKind.SKIPPED)
        val oldestKept = PullListMarkDto("2024-08-14", 2, PullListMarkKind.SKIPPED)

        // When
        val result = service.applyChanges(userId, listOf(PullListChangeDto.Mark(old, true), PullListChangeDto.Mark(oldestKept, true)))

        // Then
        assertEquals(LocalDate.of(2024, 8, 14), store.applied.single().second)
        assertEquals(listOf(oldestKept), assertIs<Result.Success<PullListResponse>>(result).value.marks)
    }

    @Test
    fun testTooManyChangesAreRefused() = runTest {
        // When
        val result = service.applyChanges(userId, List(MAX_PULL_LIST_CHANGES + 1) { PullListChangeDto.AddEntry(dc) })

        // Then
        assertIs<ApplicationError.InvalidInput>(assertIs<Result.Failure>(result).error)
        assertTrue(store.applied.isEmpty())
    }

    @Test
    fun testInvalidChangesAreRefusedWholesale() = runTest {
        // Given
        val invalid = listOf(
            PullListChangeDto.AddEntry(PullListEntryDto.Publisher(" ")),
            PullListChangeDto.RemoveEntry(PullListEntryDto.Publisher("x".repeat(MAX_NAME_LENGTH + 1))),
            PullListChangeDto.AddEntry(dc.copy(excludedSeries = List(MAX_EXCLUDED_SERIES + 1) { SeriesExclusionDto(it.toLong(), "Title") })),
            PullListChangeDto.AddEntry(dc.copy(excludedSeries = listOf(SeriesExclusionDto(1, "")))),
            PullListChangeDto.AddEntry(saga.copy(name = "")),
            PullListChangeDto.AddEntry(saga.copy(publisherName = "")),
            PullListChangeDto.AddEntry(saga.copy(toIssue = "1".repeat(MAX_ISSUE_NUMBER_LENGTH + 1))),
            PullListChangeDto.AddEntry(saga.copy(fromIssue = "12", toIssue = "5")),
            PullListChangeDto.Mark(PullListMarkDto("next week", 7, PullListMarkKind.PICKED_UP), marked = true),
            PullListChangeDto.Mark(PullListMarkDto("2024-10-02", 0, PullListMarkKind.PICKED_UP), marked = true),
        )

        // When / Then: each one, even after a valid change, fails the whole batch
        for (change in invalid) {
            val result = service.applyChanges(userId, listOf(PullListChangeDto.AddEntry(dc), change))
            assertIs<ApplicationError.InvalidInput>(assertIs<Result.Failure>(result).error, "$change")
        }
        assertTrue(store.applied.isEmpty())
    }

    @Test
    fun testStoreFailuresAreReported() = runTest {
        // Given
        store.failure = IllegalStateException("database down")

        // Then
        assertIs<ApplicationError.Unexpected>(assertIs<Result.Failure>(service.pullList(userId)).error)
        assertIs<ApplicationError.Unexpected>(assertIs<Result.Failure>(service.applyChanges(userId, listOf(PullListChangeDto.AddEntry(dc)))).error)
    }
}
