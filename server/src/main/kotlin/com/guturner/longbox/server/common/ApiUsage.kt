package com.guturner.longbox.server.common

import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.domain.monitoring.entities.ApiLimit

/**
 * Told about every request a client meant to send to an outside API (FEAT-40), for the API Monitor. It mustn't slow
 * the request down or fail it, so it only counts; the counts reach the database in the background.
 */
fun interface ApiUsageRecorder {
    fun record(
        provider: IntegrationId,
        resource: String,
        outcome: ApiRequestOutcome,
    )

    companion object {
        /** Counts nothing, for clients built without a monitor (tests, tools). */
        val NONE = ApiUsageRecorder { _, _, _ -> }
    }
}

/**
 * A provider's own count of one of its limits (FEAT-40): [limit] requests per [windowSeconds], [remaining] of them left
 * until [resetsAtEpochMillis]. Matched to a configured limit by its window.
 */
data class ReportedUsage(
    val windowSeconds: Long,
    val limit: Int,
    val remaining: Int,
    val resetsAtEpochMillis: Long?,
)

/** A client that knows its provider's own usage counts, from response headers or a usage API (FEAT-40). */
fun interface ProviderUsageReporter {
    /** What the provider last said; empty when it hasn't said, or can't be asked right now. Never throws. */
    suspend fun reported(): List<ReportedUsage>
}

/** A provider the API Monitor watches (FEAT-40): its limits from `integrations.yml`, and its own counts if it gives any. */
data class MonitoredProvider(
    val id: IntegrationId,
    val limits: List<ApiLimit>,
    /** The resources it's asked for, so a quiet one still shows; others appear as they're used. */
    val resources: List<String> = emptyList(),
    val reporter: ProviderUsageReporter? = null,
)

/**
 * A [RateLimiter] holding requests at each limit's block threshold (FEAT-40). A window of a minute or less waits for a
 * slot, as a burst limit should; a longer one refuses at once, so a page never hangs for an hour. [pacing] windows are
 * Longbox's own spacing on top, not a provider's limit.
 */
fun rateLimiterFor(
    limits: List<ApiLimit>,
    pacing: List<RateLimiter.Window> = emptyList(),
): RateLimiter = RateLimiter(
    limits.map { RateLimiter.Window(it.windowSeconds * RateLimiter.SECOND, it.blockAt, waits = it.windowSeconds <= WAITING_WINDOW_SECONDS) } + pacing,
)

private const val WAITING_WINDOW_SECONDS = 60L
