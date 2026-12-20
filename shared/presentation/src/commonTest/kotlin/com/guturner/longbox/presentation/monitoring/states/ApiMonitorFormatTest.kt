package com.guturner.longbox.presentation.monitoring.states

import kotlin.test.Test
import kotlin.test.assertEquals

class ApiMonitorFormatTest {

    private val now = 10_000_000_000L

    @Test
    fun testTimesAgo() {
        // Then
        assertEquals("just now", ApiMonitorFormat.ago(now - 30_000, now))
        assertEquals("12 min ago", ApiMonitorFormat.ago(now - 12 * 60_000, now))
        assertEquals("3 h ago", ApiMonitorFormat.ago(now - 3 * 3_600_000 - 59 * 60_000, now))
        assertEquals("7 d ago", ApiMonitorFormat.ago(now - 7 * 86_400_000L, now))
    }

    @Test
    fun testTimesToCome() {
        // Then
        assertEquals("in 40 s", ApiMonitorFormat.until(now + 40_000, now))
        assertEquals("in 5 h", ApiMonitorFormat.until(now + 5 * 3_600_000, now))
        assertEquals("now", ApiMonitorFormat.until(now - 1, now))
    }

    @Test
    fun testSpans() {
        // Then: never "0 min"
        assertEquals("1 min", ApiMonitorFormat.span(10_000))
        assertEquals("15 min", ApiMonitorFormat.span(900_000))
        assertEquals("1 h", ApiMonitorFormat.span(3_600_000))
    }
}
