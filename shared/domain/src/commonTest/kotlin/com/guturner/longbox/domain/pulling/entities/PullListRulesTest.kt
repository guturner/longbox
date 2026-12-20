package com.guturner.longbox.domain.pulling.entities

import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.pulling.constants.PullListMarkKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The pull list's rules, checked on the server (and anywhere else) before a change is saved. */
class PullListRulesTest {

    private val dc = PullListEntry.ByPublisher("DC Comics")
    private val saga = PullListEntry.BySeries(ComicBookSeriesId(500), "Saga (2012)", "Image", fromIssue = "55")
    private val mark = PullListMark(CalendarDate(2024, 10, 2), ComicBookId(7), PullListMarkKind.PICKED_UP)

    @Test
    fun testValidChangesHaveNoProblem() {
        // Given
        val changes = listOf(PullListChange.AddEntry(dc), PullListChange.AddEntry(saga), PullListChange.RemoveEntry(dc), PullListChange.Mark(mark, true))

        // Then
        assertNull(PullList.problemWith(changes))
    }

    @Test
    fun testTooManyChangesAreAProblem() {
        // Then
        assertEquals("Too many pull list changes at once.", PullList.problemWith(List(PullList.MAX_CHANGES + 1) { PullListChange.AddEntry(dc) }))
        assertNull(PullList.problemWith(List(PullList.MAX_CHANGES) { PullListChange.AddEntry(dc) }))
    }

    @Test
    fun testEachInvalidEntryOrMarkIsAProblem() {
        // Given
        val longName = "x".repeat(PullList.MAX_NAME_LENGTH + 1)
        val invalid = listOf(
            PullListChange.AddEntry(PullListEntry.ByPublisher(" ")),
            PullListChange.RemoveEntry(PullListEntry.ByPublisher(longName)),
            PullListChange.AddEntry(
                dc.copy(
                    excludedSeries = List(PullList.MAX_EXCLUDED_SERIES + 1) {
                        SeriesExclusion(ComicBookSeriesId(it.toLong()), "Title")
                    },
                ),
            ),
            PullListChange.AddEntry(dc.copy(excludedSeries = listOf(SeriesExclusion(ComicBookSeriesId(1), "")))),
            PullListChange.AddEntry(saga.copy(seriesName = "")),
            PullListChange.AddEntry(saga.copy(publisherName = longName)),
            PullListChange.AddEntry(saga.copy(toIssue = "1".repeat(PullList.MAX_ISSUE_NUMBER_LENGTH + 1))),
            PullListChange.AddEntry(saga.copy(fromIssue = "12", toIssue = "5")),
            PullListChange.Mark(mark.copy(comicBookId = ComicBookId(0)), marked = true),
        )

        // Then: each fails a batch even after a valid change
        for (change in invalid) {
            assertNotNull(change.problem, "$change")
            assertEquals(change.problem, PullList.problemWith(listOf(PullListChange.AddEntry(dc), change)))
        }
    }
}
