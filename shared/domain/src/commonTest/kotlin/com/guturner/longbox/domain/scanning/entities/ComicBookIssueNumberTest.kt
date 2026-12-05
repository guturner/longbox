package com.guturner.longbox.domain.scanning.entities

import com.guturner.longbox.domain.collecting.entities.CalendarDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ComicBookIssueNumberTest {

    private fun comicBookIssueNumber(raw: String) = ComicBookIssueNumber(raw)

    @Test
    fun testIssueNumbersSortLikeALongbox() {
        // Given
        val shuffled = listOf("10", "Annual 1", "1.MU", "2", "½", "0", "1", "100", "-1", "1/2", "1000000")

        // When
        val sorted = shuffled.map(::ComicBookIssueNumber).sorted().map { it.raw }

        // Then
        assertEquals(listOf("-1", "0", "½", "1/2", "1", "1.MU", "2", "10", "100", "1000000", "Annual 1"), sorted)
    }

    @Test
    fun testCalendarDateRoundTripsThroughEpochDay() {
        // Given
        val dates = listOf("1970-01-01", "2000-02-29", "2026-11-25", "1938-04-18")

        // Then
        dates.forEach { iso ->
            val date = CalendarDate.parse(iso)!!
            assertEquals(iso, CalendarDate.ofEpochDay(date.epochDay).toString())
        }
    }

    @Test
    fun testIntegerOrdering() {
        assertTrue(comicBookIssueNumber("1") < comicBookIssueNumber("2"))
        assertTrue(comicBookIssueNumber("10") > comicBookIssueNumber("9"))
        assertTrue(comicBookIssueNumber("100") > comicBookIssueNumber("10"))
    }

    @Test
    fun testZeroIsSmallest() {
        assertTrue(comicBookIssueNumber("0") < comicBookIssueNumber("1"))
    }

    @Test
    fun testNegativeIssues() {
        assertTrue(comicBookIssueNumber("-1") < comicBookIssueNumber("0"))
    }

    @Test
    fun testHalfIssueOrdering() {
        assertTrue(comicBookIssueNumber("0") < comicBookIssueNumber("½"))
        assertTrue(comicBookIssueNumber("½") < comicBookIssueNumber("1"))
        assertTrue(comicBookIssueNumber("1") < comicBookIssueNumber("1 1/2"))
        assertTrue(comicBookIssueNumber("1 1/2") < comicBookIssueNumber("2"))
    }

    @Test
    fun testHalfFractionForms() {
        // "½" and "1/2" both parse to numeric 0.5 and are equivalent
        assertEquals(0, comicBookIssueNumber("½").compareTo(comicBookIssueNumber("1/2")))
        // "1½" parses as issue 1 with suffix "½" (numeric=1.0), while
        // "1 1/2" parses as numeric=1.5 — they are distinct and 1½ < 1 1/2
        assertTrue(comicBookIssueNumber("1½") < comicBookIssueNumber("1 1/2"))
    }

    @Test
    fun testSuffixSameNumberOrdersAlphabetically() {
        // e.g. "12AU" vs "12MU"
        assertTrue(comicBookIssueNumber("12AU") < comicBookIssueNumber("12MU"))
    }

    @Test
    fun testAnnualSortedAfterNumericIssues() {
        // "Annual 1" has no leading number → sorts after all numeric issues
        assertTrue(comicBookIssueNumber("1000000") < comicBookIssueNumber("Annual 1"))
        assertTrue(comicBookIssueNumber("Annual 1") < comicBookIssueNumber("Special"))
    }

    @Test
    fun testPureTextOrdersAlphabeticallyAmongThemselves() {
        assertTrue(comicBookIssueNumber("Annual") < comicBookIssueNumber("Special"))
    }

    @Test
    fun testEqualIssues() {
        assertEquals(0, comicBookIssueNumber("1").compareTo(comicBookIssueNumber("1")))
        assertEquals(0, comicBookIssueNumber("Annual 1").compareTo(comicBookIssueNumber("Annual 1")))
    }

    @Test
    fun testDecimalIssues() {
        assertTrue(comicBookIssueNumber("1") < comicBookIssueNumber("1.5"))
        assertTrue(comicBookIssueNumber("1.5") < comicBookIssueNumber("2"))
    }

    @Test
    fun testToStringReturnsRaw() {
        assertEquals("1.MU", comicBookIssueNumber("1.MU").toString())
        assertEquals("Annual 1", comicBookIssueNumber("Annual 1").toString())
    }

    @Test
    fun testSortingListOfIssues() {
        val issues = listOf("10", "Annual 1", "2", "0", "1 1/2", "1").map(::ComicBookIssueNumber).sorted()
        assertEquals(listOf("0", "1", "1 1/2", "2", "10", "Annual 1"), issues.map { it.raw })
    }
}
