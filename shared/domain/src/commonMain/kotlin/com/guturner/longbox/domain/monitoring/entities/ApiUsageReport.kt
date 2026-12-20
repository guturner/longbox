package com.guturner.longbox.domain.monitoring.entities

import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.domain.monitoring.constants.ApiUsageLevel
import com.guturner.longbox.domain.monitoring.constants.ApiUsageRange
import com.guturner.longbox.domain.monitoring.constants.ApiUsageSource

/** What the API Monitor shows (FEAT-40): each provider's requests over [range], against its limits. */
data class ApiUsageReport(
    val range: ApiUsageRange,
    /** When each bar of the charts starts, in epoch millis, oldest first. */
    val bucketStarts: List<Long>,
    val providers: List<ApiProviderUsage>,
    /** When the server made it, in epoch millis: what "5 min ago" and "resets in 2 h" count from. */
    val generatedAtEpochMillis: Long,
) {
    /** Each bar's width in millis. */
    val bucketMillis: Long get() = range.bucketMinutes * MINUTE_MILLIS

    fun provider(id: IntegrationId): ApiProviderUsage? = providers.firstOrNull { it.provider == id }

    private companion object {
        const val MINUTE_MILLIS = 60_000L
    }
}

/** One provider's usage (FEAT-40). */
data class ApiProviderUsage(
    val provider: IntegrationId,
    /** What it calls the parts of its API Longbox uses, such as "issue"; per-resource limits count each alone. */
    val resources: List<String>,
    val limits: List<ApiLimit>,
    /** Each limit as it stands now; one per resource for a per-resource limit. */
    val statuses: List<ApiLimitStatus>,
    /** Requests in each bar, by resource and outcome. Bars with none are left out. */
    val requests: List<ApiUsageCount>,
    /** Each limit's busiest moment in each bar, to set against its thresholds. */
    val windows: List<ApiWindowSeries>,
) {
    fun limit(key: String): ApiLimit? = limits.firstOrNull { it.key == key }

    fun levelOf(status: ApiLimitStatus): ApiUsageLevel = limit(status.limitKey)?.levelOf(status.used) ?: ApiUsageLevel.OK

    /** The worst of its limits now: what its card is coloured by. */
    val level: ApiUsageLevel get() = statuses.map(::levelOf).maxOrNull() ?: ApiUsageLevel.OK
}

/** [count] requests to [resource] that ended as [outcome], in bar [bucket] of the report. */
data class ApiUsageCount(
    val bucket: Int,
    val resource: String,
    val outcome: ApiRequestOutcome,
    val count: Int,
)

/**
 * The most requests limit [limitKey]'s window held at any moment in each bar, one value per bar: the line its warn
 * and block thresholds are drawn against. [resource] is set for a per-resource limit, else null for all of them.
 */
data class ApiWindowSeries(
    val limitKey: String,
    val resource: String?,
    val peaks: List<Int>,
)

/**
 * A limit now (FEAT-40): [used] of it in the window, from the provider when it says ([ApiUsageSource.REPORTED]),
 * else counted by Longbox. [remaining] and [resetsAtEpochMillis] are null when nobody knows them.
 */
data class ApiLimitStatus(
    val limitKey: String,
    val resource: String?,
    val used: Int,
    val remaining: Int?,
    val resetsAtEpochMillis: Long?,
    val source: ApiUsageSource,
)
