package com.guturner.longbox.domain.monitoring.entities

/**
 * Sliding-window counts over per-minute request counts (FEAT-40): the way a provider counts "20 a minute" or "5,000 a
 * day", and the way Longbox estimates usage for a provider that doesn't report its own. Minutes are epoch minutes.
 */
object ApiUsageWindows {
    /** Requests in the [windowMinutes] up to and including [minute]. */
    fun usedAt(
        counts: Map<Long, Int>,
        windowMinutes: Int,
        minute: Long,
    ): Int = (minute - windowMinutes + 1..minute).sumOf { counts[it] ?: 0 }

    /**
     * For each of [bucketCount] bars of [bucketMinutes] from [firstMinute], the most requests the window held at the end
     * of any minute in the bar. A minute's burst shows in an hour-wide bar, which an average would hide.
     */
    fun peaks(
        counts: Map<Long, Int>,
        windowMinutes: Int,
        firstMinute: Long,
        bucketMinutes: Int,
        bucketCount: Int,
    ): List<Int> {
        require(windowMinutes > 0 && bucketMinutes > 0 && bucketCount >= 0) { "Windows and bars need a length" }
        val peaks = IntArray(bucketCount)
        var running = usedAt(counts, windowMinutes, firstMinute - 1)
        for (offset in 0 until bucketMinutes.toLong() * bucketCount) {
            val minute = firstMinute + offset
            running += (counts[minute] ?: 0) - (counts[minute - windowMinutes] ?: 0)
            val bar = (offset / bucketMinutes).toInt()
            if (running > peaks[bar]) peaks[bar] = running
        }
        return peaks.toList()
    }

    /**
     * When the window frees its first slot again: the oldest minute still in it, plus the window. Null with nothing in
     * the window. In epoch minutes.
     */
    fun freesAt(
        counts: Map<Long, Int>,
        windowMinutes: Int,
        minute: Long,
    ): Long? = (minute - windowMinutes + 1..minute).firstOrNull { (counts[it] ?: 0) > 0 }?.plus(windowMinutes)
}
