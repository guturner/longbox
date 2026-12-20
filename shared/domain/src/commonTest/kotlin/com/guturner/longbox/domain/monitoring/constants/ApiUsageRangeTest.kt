package com.guturner.longbox.domain.monitoring.constants

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ApiUsageRangeTest {

    @Test
    fun testEachRangeHasItsBars() {
        // Then
        assertEquals(listOf(60, 96, 168), ApiUsageRange.entries.map { it.bucketCount })
    }

    @Test
    fun testRangesAreNamedInTheQueryString() {
        // Then
        assertEquals(ApiUsageRange.WEEK, ApiUsageRange.of(" Week "))
        assertEquals("day", ApiUsageRange.DAY.key)
        assertNull(ApiUsageRange.of("year"))
        assertNull(ApiUsageRange.of(null))
    }

    @Test
    fun testTheStoreKeepsTheLongestRangeAndADay() {
        // Then
        assertEquals(ApiUsageRange.WEEK.minutes + 24 * 60, ApiUsageRange.RETENTION_MINUTES)
    }

    @Test
    fun testOnlyHeldBackRequestsWentUnsent() {
        // Then
        assertFalse(ApiRequestOutcome.HELD_BACK.wasSent)
        assertTrue(ApiRequestOutcome.entries.filter { it != ApiRequestOutcome.HELD_BACK }.all { it.wasSent })
    }
}
