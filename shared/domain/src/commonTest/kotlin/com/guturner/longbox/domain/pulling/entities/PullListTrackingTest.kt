package com.guturner.longbox.domain.pulling.entities

import com.guturner.longbox.domain.Fixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PullListTrackingTest {

    private val batman5 = Fixtures.comicBook(5, Fixtures.batmanComicBookSeries, "5")
    private val batman6 = Fixtures.comicBook(6, Fixtures.batmanComicBookSeries, "6")

    @Test
    fun testTheEntriesForASeriesAndAnIssue() {
        // When
        val series = PullListTracking.seriesEntry(batman5)
        val issue = PullListTracking.issueEntry(batman5)

        // Then: an issue is a one-issue range, shown and matched like any range
        assertEquals(PullListEntry.BySeries(Fixtures.batmanComicBookSeries.id, "Batman (2016)", "DC Comics"), series)
        assertEquals("Batman (2016) (DC Comics) · #5", issue.displayName)
        assertEquals(true, issue.matches(batman5))
        assertEquals(false, issue.matches(batman6))
    }

    @Test
    fun testNothingTracked() {
        assertEquals(PullListTracking(tracksSeries = false, tracksIssue = false, alsoCoveredBy = null), PullListTracking.of(batman5, emptyList()))
    }

    @Test
    fun testTheSeriesOrTheIssue() {
        // Given
        val series = PullListTracking.seriesEntry(batman5)
        val issue = PullListTracking.issueEntry(batman5)

        // When / Then
        assertEquals(PullListTracking(true, false, null), PullListTracking.of(batman5, listOf(series)))
        assertEquals(PullListTracking(false, true, null), PullListTracking.of(batman5, listOf(issue)))
        assertEquals(PullListTracking(true, true, null), PullListTracking.of(batman5, listOf(series, issue)))
        assertEquals(PullListTracking(false, false, null), PullListTracking.of(batman6, listOf(issue)), "another issue's entry isn't this one's")
    }

    @Test
    fun testTheSameIssueWrittenWithAHash() {
        // Given: the pull list builder lets people type "#5"
        val typed = PullListTracking.seriesEntry(batman5).copy(fromIssue = "#5", toIssue = "5")

        // When / Then
        assertEquals(true, PullListTracking.of(batman5, listOf(typed)).tracksIssue)
    }

    @Test
    fun testCoveredByAnotherEntry() {
        // Given
        val publisher = PullListEntry.ByPublisher("DC Comics")
        val range = PullListTracking.seriesEntry(batman5).copy(fromIssue = "1", toIssue = "10")

        // When / Then: the toggles stay off, and the page says why the issue is on the list anyway
        assertEquals(PullListTracking(false, false, publisher), PullListTracking.of(batman5, listOf(publisher)))
        assertEquals(PullListTracking(false, false, range), PullListTracking.of(batman5, listOf(range)))
        assertNull(PullListTracking.of(batman5, listOf(publisher, PullListTracking.seriesEntry(batman5))).alsoCoveredBy)
    }
}
