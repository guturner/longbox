package com.guturner.longbox.presentation.monitoring.states

/** How the API Monitor writes times (FEAT-40): relative to when the server made the report, so time zones don't matter. */
object ApiMonitorFormat {
    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE
    private const val DAY = 24 * HOUR

    /** "just now", "12 min ago", "3 h ago", "2 d ago". */
    fun ago(
        epochMillis: Long,
        nowEpochMillis: Long,
    ): String {
        val elapsed = nowEpochMillis - epochMillis
        return if (elapsed < MINUTE) "just now" else "${span(elapsed)} ago"
    }

    /** "in 40 s", "in 12 min", "in 5 h"; "now" for a time already past. */
    fun until(
        epochMillis: Long,
        nowEpochMillis: Long,
    ): String {
        val left = epochMillis - nowEpochMillis
        return when {
            left <= 0 -> "now"
            left < MINUTE -> "in ${left / 1_000} s"
            else -> "in ${span(left)}"
        }
    }

    /** "1 min", "3 h", "2 d", rounded down to the largest whole unit. */
    fun span(millis: Long): String = when {
        millis >= DAY -> "${millis / DAY} d"
        millis >= HOUR -> "${millis / HOUR} h"
        else -> "${(millis / MINUTE).coerceAtLeast(1)} min"
    }
}
