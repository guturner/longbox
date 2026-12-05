package com.guturner.longbox.ui.components

/** "just now", "5m ago", "3h ago" or "2d ago": how long before [nowMillis] [epochMillis] was. */
internal fun relativeTime(
    epochMillis: Long,
    nowMillis: Long,
): String {
    val diff = nowMillis - epochMillis
    return when {
        diff < 60_000L -> "just now"
        diff < 3_600_000L -> "${diff / 60_000L}m ago"
        diff < 86_400_000L -> "${diff / 3_600_000L}h ago"
        else -> "${diff / 86_400_000L}d ago"
    }
}
