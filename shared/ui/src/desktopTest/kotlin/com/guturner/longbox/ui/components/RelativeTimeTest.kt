package com.guturner.longbox.ui.components

import com.guturner.longbox.ui.components.relativeTime
import kotlin.test.Test
import kotlin.test.assertEquals

class RelativeTimeTest {

    @Test
    fun testTheLargestWholeUnitIsUsed() {
        val minute = 60_000L
        val hour = 60 * minute
        val ages = listOf(
            0L to "just now",
            minute - 1 to "just now",
            minute to "1m ago",
            hour - 1 to "59m ago",
            hour to "1h ago",
            24 * hour - 1 to "23h ago",
            50 * hour to "2d ago",
        )

        ages.forEach { (age, expected) -> assertEquals(expected, relativeTime(epochMillis = 1_000, nowMillis = 1_000 + age)) }
    }
}
