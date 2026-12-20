package com.guturner.longbox.domain.monitoring.constants

/** How far back the API Monitor looks (FEAT-40), and how wide each bar of its charts is. */
enum class ApiUsageRange(
    val label: String,
    val minutes: Int,
    val bucketMinutes: Int,
) {
    HOUR("Last hour", 60, 1),
    DAY("Last 24 hours", 24 * 60, 15),
    WEEK("Last 7 days", 7 * 24 * 60, 60),
    ;

    val bucketCount: Int get() = minutes / bucketMinutes

    /** Its name in the API's query string. */
    val key: String get() = name.lowercase()

    companion object {
        fun of(key: String?): ApiUsageRange? = entries.firstOrNull { it.key == key?.trim()?.lowercase() }

        /** How long the server keeps the counts: the longest range, plus a day for the longest window before it. */
        const val RETENTION_MINUTES = 8 * 24 * 60
    }
}
