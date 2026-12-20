package com.guturner.longbox.contract.monitoring.mappers

import com.guturner.longbox.contract.monitoring.dtos.ApiLimitDto
import com.guturner.longbox.contract.monitoring.dtos.ApiLimitStatusDto
import com.guturner.longbox.contract.monitoring.dtos.ApiProviderUsageDto
import com.guturner.longbox.contract.monitoring.dtos.ApiUsageCountDto
import com.guturner.longbox.contract.monitoring.dtos.ApiUsageResponse
import com.guturner.longbox.contract.monitoring.dtos.ApiWindowSeriesDto
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.domain.monitoring.constants.ApiUsageRange
import com.guturner.longbox.domain.monitoring.constants.ApiUsageSource
import com.guturner.longbox.domain.monitoring.entities.ApiLimit
import com.guturner.longbox.domain.monitoring.entities.ApiLimitStatus
import com.guturner.longbox.domain.monitoring.entities.ApiProviderUsage
import com.guturner.longbox.domain.monitoring.entities.ApiUsageCount
import com.guturner.longbox.domain.monitoring.entities.ApiUsageReport
import com.guturner.longbox.domain.monitoring.entities.ApiWindowSeries

/** The API Monitor's report on the wire (FEAT-40). What a newer server sends that this app doesn't know is left out. */
object ApiUsageMapper {
    fun asApiUsageResponse(report: ApiUsageReport) = ApiUsageResponse(
        range = report.range.key,
        bucketStarts = report.bucketStarts,
        generatedAt = report.generatedAtEpochMillis,
        providers = report.providers.map { provider ->
            ApiProviderUsageDto(
                provider = provider.provider.value,
                resources = provider.resources,
                limits = provider.limits.map { ApiLimitDto(it.key, it.requests, it.windowSeconds, it.warnAt, it.blockAt, it.perResource) },
                statuses = provider.statuses.map { ApiLimitStatusDto(it.limitKey, it.resource, it.used, it.remaining, it.resetsAtEpochMillis, it.source.name) },
                requests = provider.requests.map { ApiUsageCountDto(it.bucket, it.resource, it.outcome.name, it.count) },
                windows = provider.windows.map { ApiWindowSeriesDto(it.limitKey, it.resource, it.peaks) },
            )
        },
    )

    /** Null when the server answered for a range this app doesn't know. */
    fun asApiUsageReport(dto: ApiUsageResponse): ApiUsageReport? {
        val range = ApiUsageRange.of(dto.range) ?: return null
        return ApiUsageReport(
            range = range,
            bucketStarts = dto.bucketStarts,
            generatedAtEpochMillis = dto.generatedAt,
            providers = dto.providers.mapNotNull { provider ->
                val id = IntegrationId.parse(provider.provider) ?: return@mapNotNull null
                ApiProviderUsage(
                    provider = id,
                    resources = provider.resources,
                    limits = provider.limits.mapNotNull(::asApiLimit),
                    statuses = provider.statuses.map {
                        ApiLimitStatus(
                            limitKey = it.limitKey,
                            resource = it.resource,
                            used = it.used,
                            remaining = it.remaining,
                            resetsAtEpochMillis = it.resetsAt,
                            source = ApiUsageSource.entries.firstOrNull { source -> source.name == it.source } ?: ApiUsageSource.ESTIMATED,
                        )
                    },
                    requests = provider.requests.mapNotNull { count ->
                        ApiRequestOutcome.entries.firstOrNull { it.name == count.outcome }?.let { ApiUsageCount(count.bucket, count.resource, it, count.count) }
                    },
                    windows = provider.windows.map { ApiWindowSeries(it.limitKey, it.resource, it.peaks) },
                )
            },
        )
    }

    /** Null for a limit that doesn't hold together, rather than failing the whole report. */
    private fun asApiLimit(dto: ApiLimitDto): ApiLimit? = try {
        ApiLimit(dto.key, dto.requests, dto.windowSeconds, warnAt = dto.warnAt, blockAt = dto.blockAt, perResource = dto.perResource)
    } catch (e: IllegalArgumentException) {
        null
    }
}
