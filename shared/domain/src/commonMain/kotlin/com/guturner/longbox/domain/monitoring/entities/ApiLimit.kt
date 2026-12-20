package com.guturner.longbox.domain.monitoring.entities

import com.guturner.longbox.domain.monitoring.constants.ApiUsageLevel

/**
 * One of a provider's rate limits (FEAT-40), from `integrations.yml`: at most [requests] in any [windowSeconds], as the
 * provider publishes it. At [warnAt] requests in the window the API Monitor warns; at [blockAt] Longbox holds requests
 * back until the window frees up, so the provider's own limit is never reached. Read-only in the apps: the thresholds
 * are the server's configuration. [perResource] limits count each resource (a ComicVine endpoint) on its own.
 */
data class ApiLimit(
    /** Its name in `integrations.yml`, such as "burst". */
    val key: String,
    val requests: Int,
    val windowSeconds: Long,
    val warnAt: Int,
    val blockAt: Int,
    val perResource: Boolean = false,
) {
    init {
        require(requests > 0) { "limits.$key.requests must be at least 1" }
        require(windowSeconds > 0) { "limits.$key needs a window" }
        require(blockAt in 1..requests) { "limits.$key.blockAt must be 1 to its requests ($requests)" }
        require(warnAt in 1..blockAt) { "limits.$key.warnAt must be 1 to its blockAt ($blockAt)" }
    }

    /** The window in whole minutes, as the usage counts are kept (at least one). */
    val windowMinutes: Int get() = ((windowSeconds + SECONDS_PER_MINUTE - 1) / SECONDS_PER_MINUTE).toInt().coerceAtLeast(1)

    /** "20 per minute", "200 per hour per resource". */
    val description: String
        get() = "$requests per ${windowLabel(windowSeconds)}" + if (perResource) " per resource" else ""

    fun levelOf(used: Int): ApiUsageLevel = when {
        used >= blockAt -> ApiUsageLevel.BLOCK
        used >= warnAt -> ApiUsageLevel.WARN
        else -> ApiUsageLevel.OK
    }

    companion object {
        private const val SECONDS_PER_MINUTE = 60L

        /** The named windows `integrations.yml` takes, in seconds. */
        val WINDOWS: Map<String, Long> = mapOf("second" to 1, "minute" to 60, "hour" to 3_600, "day" to 86_400)

        fun windowLabel(seconds: Long): String = WINDOWS.entries.firstOrNull { it.value == seconds }?.key ?: "$seconds seconds"
    }
}
