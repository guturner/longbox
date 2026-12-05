package com.guturner.longbox.domain.collecting.entities

import com.guturner.longbox.domain.pulling.entities.ComicBookReleaseWeek
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CalendarDateTest {

    @Test
    fun testDateHappyPath() {
        // Given
        val date = CalendarDate(2024, 10, 9)

        // Then
        assertEquals(2024, date.year)
        assertEquals(10, date.month)
        assertEquals(9, date.day)
    }

    @Test
    fun testInvalidMonthThrowsIllegalArgumentException() {
        assertFailsWith<IllegalArgumentException> { CalendarDate(2024, 0, 1) }
        assertFailsWith<IllegalArgumentException> { CalendarDate(2024, 13, 1) }
    }

    @Test
    fun testInvalidDayThrowsIllegalArgumentException() {
        assertFailsWith<IllegalArgumentException> { CalendarDate(2024, 1, 0) }
        assertFailsWith<IllegalArgumentException> { CalendarDate(2024, 1, 32) }
        assertFailsWith<IllegalArgumentException> { CalendarDate(2024, 4, 31) } // April has 30
    }

    @Test
    fun testLeapDayHappyPath() {
        assertNotNull(CalendarDate(2024, 2, 29)) // 2024 is a leap year
    }

    @Test
    fun testInvalidLeapDayThrowsIllegalArgumentException() {
        assertFailsWith<IllegalArgumentException> { CalendarDate(2023, 2, 29) }
    }

    @Test
    fun testInvalidLeapCenturyThrowsIllegalArgumentException() {
        assertFailsWith<IllegalArgumentException> { CalendarDate(1900, 2, 29) }
    }

    @Test
    fun testQuadCenturyYearIsLeap() {
        assertNotNull(CalendarDate(2000, 2, 29))
    }

    @Test
    fun testToStringIso8601() {
        assertEquals("2024-10-09", CalendarDate(2024, 10, 9).toString())
        assertEquals("2026-01-01", CalendarDate(2026, 1, 1).toString())
    }

    @Test
    fun testParseIso8601() {
        assertEquals(CalendarDate(2024, 10, 9), CalendarDate.parse("2024-10-09"))
    }

    @Test
    fun testParseStripsTimeComponent() {
        assertEquals(CalendarDate(2026, 11, 23), CalendarDate.parse("2026-11-23T00:00:00"))
    }

    @Test
    fun testParseNullOnMalformed() {
        assertNull(CalendarDate.parse("not-a-date"))
        assertNull(CalendarDate.parse("2024/10/09"))
        assertNull(CalendarDate.parse(""))
    }

    @Test
    fun testParseNullOnInvalidDate() {
        assertNull(CalendarDate.parse("2024-13-01"))
        assertNull(CalendarDate.parse("2024-00-01"))
    }

    @Test
    fun testEpochDayHappyPath() {
        // Given
        val dates = listOf(
            CalendarDate(1970, 1, 1),
            CalendarDate(2000, 1, 1),
            CalendarDate(2024, 10, 9),
            CalendarDate(2026, 11, 23),
        )

        // Then
        dates.forEach { d ->
            assertEquals(d, CalendarDate.ofEpochDay(d.epochDay), "Roundtrip failed for $d")
        }
    }

    @Test
    fun testEpochDayUnixEpoch() {
        assertEquals(0L, CalendarDate(1970, 1, 1).epochDay)
    }

    @Test
    fun testDayOfWeekThursday1970() {
        assertEquals(4, CalendarDate(1970, 1, 1).dayOfWeek) // 1970-01-01 was a Thursday
    }

    @Test
    fun testDayOfWeekMonday() {
        assertEquals(1, CalendarDate(2026, 11, 23).dayOfWeek) // known Monday
    }

    @Test
    fun testDayOfWeekWednesday() {
        assertEquals(3, CalendarDate(2026, 11, 25).dayOfWeek) // new-comic Wednesday
    }

    @Test
    fun testPlusDaysHappyPath() {
        // Given
        val monday = CalendarDate(2026, 11, 23)

        // Then
        assertEquals(CalendarDate(2026, 11, 25), monday.plusDays(2))
        assertEquals(CalendarDate(2026, 11, 30), monday.plusDays(7))
    }

    @Test
    fun testPlusDaysCrossesMonthBoundary() {
        assertEquals(CalendarDate(2026, 12, 1), CalendarDate(2026, 11, 30).plusDays(1))
    }

    @Test
    fun testPlusDaysCrossesYearBoundary() {
        assertEquals(CalendarDate(2027, 1, 1), CalendarDate(2026, 12, 31).plusDays(1))
    }

    @Test
    fun testCompareToHappyPath() {
        // Given
        val earlier = CalendarDate(2024, 1, 1)
        val later = CalendarDate(2024, 1, 2)

        // Then
        assertTrue(earlier < later)
        assertTrue(later > earlier)
        assertEquals(0, earlier.compareTo(earlier))
    }

    @Test
    fun testDayOfWeek() {
        assertEquals(4, CalendarDate(1970, 1, 1).dayOfWeek) // Thursday
        assertEquals(1, CalendarDate(2026, 11, 23).dayOfWeek) // Monday
        assertEquals(7, CalendarDate(2026, 11, 22).dayOfWeek) // Sunday
    }

    @Test
    fun testReleaseWeekRunsSundayToSaturday() {
        // Given
        val week = ComicBookReleaseWeek.containing(CalendarDate(2026, 11, 23))

        // Then
        assertEquals(CalendarDate(2026, 11, 22), week.start)
        assertEquals(CalendarDate(2026, 11, 28), week.end)
        assertEquals(CalendarDate(2026, 11, 25), week.wednesday)
        assertEquals(CalendarDate(2026, 11, 15), week.previous().start)
    }

    @Test
    fun testParseRejectsImpossibleDates() {
        assertEquals(null, CalendarDate.parse("2026-02-30"))
        assertEquals(null, CalendarDate.parse("not-a-date"))
    }
}
