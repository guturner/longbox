package com.guturner.longbox.presentation.monitoring.states

import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.domain.monitoring.constants.ApiUsageLevel
import com.guturner.longbox.domain.monitoring.constants.ApiUsageRange
import com.guturner.longbox.domain.monitoring.entities.ApiLimit
import com.guturner.longbox.domain.monitoring.entities.ApiLimitStatus
import com.guturner.longbox.domain.monitoring.entities.ApiProviderUsage
import com.guturner.longbox.domain.monitoring.entities.ApiUsageReport
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.UiMessage

/**
 * The API Monitor (FEAT-40): one provider's requests over [range], filtered by [resource] and [outcomes], with the
 * [limitKey] limit's window drawn against its warn and block thresholds. The thresholds come from the server's
 * configuration and can't be changed here.
 */
data class ApiMonitorState(
    val range: ApiUsageRange = ApiUsageRange.DAY,
    val report: Loadable<ApiUsageReport> = Loadable.Loading,
    /** Fetching again with the last report still showing. */
    val isRefreshing: Boolean = false,
    /** Why the last refresh failed, with the report before it still showing. */
    val refreshError: UiMessage? = null,
    /** Null for the report's first provider. */
    val provider: IntegrationId? = null,
    /** Null for the provider's first limit. */
    val limitKey: String? = null,
    /** Null for every resource. */
    val resource: String? = null,
    val outcomes: Set<ApiRequestOutcome> = ApiRequestOutcome.entries.toSet(),
    /** The bar tapped or pointed at, whose numbers show under the chart. */
    val selectedBucket: Int? = null,
) {
    private val ready: ApiUsageReport? get() = (report as? Loadable.Ready)?.value

    val providers: List<ApiProviderUsage> get() = ready?.providers.orEmpty()

    val providerUsage: ApiProviderUsage?
        get() = ready?.let { report -> provider?.let(report::provider) ?: report.providers.firstOrNull() }

    val limit: ApiLimit? get() = providerUsage?.let { usage -> limitKey?.let(usage::limit) ?: usage.limits.firstOrNull() }

    /** What the chart draws, or null before a report. */
    val chart: ApiMonitorChart? get() = ready?.let { report -> providerUsage?.let { ApiMonitorChart.of(report, it, limit, resource, outcomes) } }

    /** The limits as they stand now, for the shown resource (all of them when none is picked). */
    val statuses: List<ApiLimitStatus>
        get() = providerUsage?.statuses.orEmpty().filter { resource == null || it.resource == null || it.resource == resource }
}

/**
 * The API Monitor's chart (FEAT-40): a bar per bucket, stacked by outcome, and the chosen limit's window as a line, with
 * its warn and block thresholds and the provider's own limit as fixed lines. [maxValue] is the top of the scale.
 */
data class ApiMonitorChart(
    val bucketStarts: List<Long>,
    val bucketMillis: Long,
    val generatedAtEpochMillis: Long,
    /** Requests in each bar, by outcome, for the chosen resource and outcomes. */
    val bars: List<Map<ApiRequestOutcome, Int>>,
    /** The window's fullest moment in each bar; null without a limit. */
    val window: List<Int>?,
    val limit: ApiLimit?,
    /** "all resources" for a limit counted across them, else the resource its line is for. */
    val windowScope: String?,
) {
    val maxValue: Int
        get() = maxOf(
            bars.maxOfOrNull { it.values.sum() } ?: 0,
            window?.maxOrNull() ?: 0,
            limit?.blockAt ?: 0,
            1,
        )

    /** The worst the window reached in the range. */
    val peakLevel: ApiUsageLevel get() = limit?.let { limit -> window?.maxOrNull()?.let(limit::levelOf) } ?: ApiUsageLevel.OK

    /** Everything about bar [index], for its tooltip. */
    fun details(index: Int): ApiMonitorBarDetails? {
        val bar = bars.getOrNull(index) ?: return null
        return ApiMonitorBarDetails(
            index = index,
            startEpochMillis = bucketStarts[index],
            endEpochMillis = bucketStarts[index] + bucketMillis,
            byOutcome = bar,
            total = bar.values.sum(),
            windowPeak = window?.getOrNull(index),
            level = limit?.let { limit -> window?.getOrNull(index)?.let(limit::levelOf) },
        )
    }

    companion object {
        fun of(
            report: ApiUsageReport,
            usage: ApiProviderUsage,
            limit: ApiLimit?,
            resource: String?,
            outcomes: Set<ApiRequestOutcome>,
        ): ApiMonitorChart {
            val bars = List(report.bucketStarts.size) { mutableMapOf<ApiRequestOutcome, Int>() }
            usage.requests
                .filter { (resource == null || it.resource == resource) && it.outcome in outcomes }
                .forEach { count ->
                    bars.getOrNull(count.bucket)?.let { bar -> bar[count.outcome] = (bar[count.outcome] ?: 0) + count.count }
                }
            val window = limit?.let { limit ->
                val series = usage.windows.filter { it.limitKey == limit.key }
                when {
                    !limit.perResource -> series.firstOrNull { it.resource == null }?.peaks

                    resource != null -> series.firstOrNull { it.resource == resource }?.peaks

                    // Every resource has its own window: the line follows whichever is fullest.
                    else -> busiest(series.map { it.peaks })
                }
            }
            val scope = when {
                limit == null -> null
                !limit.perResource -> "all resources"
                resource != null -> resource
                else -> "the busiest resource"
            }
            return ApiMonitorChart(report.bucketStarts, report.bucketMillis, report.generatedAtEpochMillis, bars, window, limit, scope)
        }

        /** Bar by bar, the fullest of [windows]; null when there are none. */
        private fun busiest(windows: List<List<Int>>): List<Int>? {
            if (windows.isEmpty()) return null
            return List(windows.maxOf { it.size }) { bar -> windows.maxOf { it.getOrElse(bar) { 0 } } }
        }
    }
}

/** One bar of the chart, as its tooltip shows it. */
data class ApiMonitorBarDetails(
    val index: Int,
    val startEpochMillis: Long,
    val endEpochMillis: Long,
    val byOutcome: Map<ApiRequestOutcome, Int>,
    val total: Int,
    val windowPeak: Int?,
    val level: ApiUsageLevel?,
)
