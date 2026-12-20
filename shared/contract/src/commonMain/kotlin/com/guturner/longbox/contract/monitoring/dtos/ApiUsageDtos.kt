package com.guturner.longbox.contract.monitoring.dtos

import kotlinx.serialization.Serializable

/**
 * `GET /api/v1/api-usage?range=hour|day|week` (FEAT-40): the server's outside API usage, for the API Monitor. Times are
 * epoch millis; [bucketStarts] are the charts' bars, oldest first.
 */
@Serializable
data class ApiUsageResponse(
    val range: String,
    val bucketStarts: List<Long> = emptyList(),
    val providers: List<ApiProviderUsageDto> = emptyList(),
    val generatedAt: Long = 0,
)

@Serializable
data class ApiProviderUsageDto(
    val provider: String,
    val resources: List<String> = emptyList(),
    val limits: List<ApiLimitDto> = emptyList(),
    val statuses: List<ApiLimitStatusDto> = emptyList(),
    val requests: List<ApiUsageCountDto> = emptyList(),
    val windows: List<ApiWindowSeriesDto> = emptyList(),
)

/** A limit from the server's `integrations.yml`, with its warn and block thresholds as request counts. */
@Serializable
data class ApiLimitDto(
    val key: String,
    val requests: Int,
    val windowSeconds: Long,
    val warnAt: Int,
    val blockAt: Int,
    val perResource: Boolean = false,
)

/** [source] is REPORTED (the provider's own count) or ESTIMATED (Longbox's). */
@Serializable
data class ApiLimitStatusDto(
    val limitKey: String,
    val resource: String? = null,
    val used: Int,
    val remaining: Int? = null,
    val resetsAt: Long? = null,
    val source: String,
)

/** [outcome] is SUCCEEDED, RATE_LIMITED, FAILED or HELD_BACK. */
@Serializable
data class ApiUsageCountDto(
    val bucket: Int,
    val resource: String,
    val outcome: String,
    val count: Int,
)

@Serializable
data class ApiWindowSeriesDto(
    val limitKey: String,
    val resource: String? = null,
    val peaks: List<Int> = emptyList(),
)
