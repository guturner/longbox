package com.guturner.longbox.domain.monitoring.entities

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ApiUsageWindowsTest {

    @Test
    fun testUsedCountsTheWindowUpToTheMinute() {
        // Given
        val counts = mapOf(1L to 5, 3L to 2, 4L to 1)

        // Then: a three-minute window ending at 4 holds minutes 2 to 4
        assertEquals(3, ApiUsageWindows.usedAt(counts, windowMinutes = 3, minute = 4))
        assertEquals(8, ApiUsageWindows.usedAt(counts, windowMinutes = 4, minute = 4))
        assertEquals(0, ApiUsageWindows.usedAt(counts, windowMinutes = 1, minute = 2))
    }

    @Test
    fun testAMinutesBurstShowsInAnHourWideBar() {
        // Given: 18 requests in one minute, early in the first hour
        val counts = mapOf(5L to 18, 70L to 2)

        // When
        val peaks = ApiUsageWindows.peaks(counts, windowMinutes = 1, firstMinute = 0, bucketMinutes = 60, bucketCount = 2)

        // Then: the burst, not an hour's average
        assertEquals(listOf(18, 2), peaks)
    }

    @Test
    fun testALongWindowCarriesRequestsFromBeforeTheRange() {
        // Given: 30 requests before the range starts, and 10 inside it
        val counts = mapOf(-100L to 30, 10L to 10)

        // When: a 24-hour window, two 15-minute bars from minute 0
        val peaks = ApiUsageWindows.peaks(counts, windowMinutes = 1_440, firstMinute = 0, bucketMinutes = 15, bucketCount = 2)

        // Then
        assertEquals(listOf(40, 40), peaks)
    }

    @Test
    fun testRequestsLeaveTheWindowAsItSlides() {
        // Given: a two-minute window
        val counts = mapOf(0L to 4, 1L to 1)

        // When: one-minute bars
        val peaks = ApiUsageWindows.peaks(counts, windowMinutes = 2, firstMinute = 0, bucketMinutes = 1, bucketCount = 4)

        // Then
        assertEquals(listOf(4, 5, 1, 0), peaks)
    }

    @Test
    fun testTheWindowFreesUpWhenItsOldestRequestLeaves() {
        // Given
        val counts = mapOf(10L to 1, 12L to 1)

        // Then
        assertEquals(70L, ApiUsageWindows.freesAt(counts, windowMinutes = 60, minute = 20))
        assertNull(ApiUsageWindows.freesAt(emptyMap(), windowMinutes = 60, minute = 20))
    }
}
