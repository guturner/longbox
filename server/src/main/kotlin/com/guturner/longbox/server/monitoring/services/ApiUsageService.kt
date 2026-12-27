package com.guturner.longbox.server.monitoring.services

import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.domain.monitoring.constants.ApiUsageRange
import com.guturner.longbox.domain.monitoring.constants.ApiUsageSource
import com.guturner.longbox.domain.monitoring.entities.ApiLimit
import com.guturner.longbox.domain.monitoring.entities.ApiLimitStatus
import com.guturner.longbox.domain.monitoring.entities.ApiProviderUsage
import com.guturner.longbox.domain.monitoring.entities.ApiUsageCount
import com.guturner.longbox.domain.monitoring.entities.ApiUsageReport
import com.guturner.longbox.domain.monitoring.entities.ApiUsageWindows
import com.guturner.longbox.domain.monitoring.entities.ApiWindowSeries
import com.guturner.longbox.server.common.ApiUsageRecorder
import com.guturner.longbox.server.common.MonitoredProvider
import com.guturner.longbox.server.common.ReportedUsage
import com.guturner.longbox.server.monitoring.ports.ApiUsageRow
import com.guturner.longbox.server.monitoring.ports.ApiUsageStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.util.concurrent.ConcurrentHashMap

/**
 * The API Monitor's counts (FEAT-40). Every client tells it what became of each request it meant to send; it counts in
 * memory, so a request is never slowed or failed by it, and [flush] writes the counts to [store] in the background.
 * [usage] reads them back as charts against each provider's limits from `integrations.yml`, with the provider's own
 * count of a limit where it gives one ([ApiUsageSource.REPORTED]) and Longbox's sliding-window count where it doesn't.
 */
class ApiUsageService(
    private val store: ApiUsageStore,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) : ApiUsageRecorder {
    private val log = LoggerFactory.getLogger(ApiUsageService::class.java)

    private data class Key(
        val provider: IntegrationId,
        val resource: String,
        val minute: Long,
        val outcome: ApiRequestOutcome,
    )

    /** Counted but not yet written. merge and remove are atomic per key, so no request is lost to a flush. */
    private val pending = ConcurrentHashMap<Key, Int>()

    @Volatile
    private var providers: List<MonitoredProvider> = emptyList()

    /** The providers to report on, once their clients are built (they're what tell this service about requests). */
    fun monitor(providers: List<MonitoredProvider>) {
        this.providers = providers
    }

    /** The providers it reports on. */
    val monitored: List<MonitoredProvider> get() = providers

    override fun record(
        provider: IntegrationId,
        resource: String,
        outcome: ApiRequestOutcome,
    ) {
        pending.merge(Key(provider, resource, nowMillis() / MINUTE_MILLIS, outcome), 1, Int::plus)
    }

    /** Writes what's been counted; if the database can't take it, it's kept for the next try. */
    suspend fun flush() {
        val taken = pending.keys.mapNotNull { key -> pending.remove(key)?.let { key to it } }
        if (taken.isEmpty()) return
        try {
            store.add(taken.map { (key, count) -> ApiUsageRow(key.provider, key.resource, key.minute, key.outcome, count) })
        } catch (e: CancellationException) {
            taken.forEach { (key, count) -> pending.merge(key, count, Int::plus) }
            throw e
        } catch (e: Exception) {
            log.warn("Couldn't save API usage counts; keeping them for the next try: {}", e.javaClass.simpleName)
            taken.forEach { (key, count) -> pending.merge(key, count, Int::plus) }
        }
    }

    /** Forgets counts older than the monitor shows. */
    suspend fun prune() = store.pruneBefore(nowMillis() / MINUTE_MILLIS - ApiUsageRange.RETENTION_MINUTES)

    /** Flushes every [flushEveryMillis] and prunes every hour, until [scope] ends; a last flush on the way out. */
    fun start(
        scope: CoroutineScope,
        flushEveryMillis: Long = FLUSH_MILLIS,
    ): Job = scope.launch {
        var sincePrune = PRUNE_MILLIS // due with the first flush
        try {
            while (isActive) {
                delay(flushEveryMillis)
                flush()
                sincePrune += flushEveryMillis
                if (sincePrune >= PRUNE_MILLIS) {
                    runCatching { prune() }.onFailure { log.warn("Couldn't prune API usage: {}", it.javaClass.simpleName) }
                    sincePrune = 0
                }
            }
        } finally {
            withContext(NonCancellable) { flush() }
        }
    }

    /** Each monitored provider's requests over [range], against its limits. */
    suspend fun usage(range: ApiUsageRange): ApiUsageReport {
        val now = nowMillis()
        val nowMinute = now / MINUTE_MILLIS
        val bucket = range.bucketMinutes
        val lastBucket = Math.floorDiv(nowMinute, bucket.toLong()) * bucket
        val firstMinute = lastBucket - (range.bucketCount - 1L) * bucket
        val watched = providers
        val longestWindow = watched.flatMap { it.limits }.maxOfOrNull { it.windowMinutes } ?: 1
        val rows =
            store.since(firstMinute - longestWindow) + pending.map { (key, count) -> ApiUsageRow(key.provider, key.resource, key.minute, key.outcome, count) }

        return ApiUsageReport(
            range = range,
            bucketStarts = (0 until range.bucketCount).map { (firstMinute + it.toLong() * bucket) * MINUTE_MILLIS },
            providers = watched.map { provider ->
                providerUsage(provider, rows.filter { it.provider == provider.id }, range, firstMinute, nowMinute, now)
            },
            generatedAtEpochMillis = now,
        )
    }

    private suspend fun providerUsage(
        provider: MonitoredProvider,
        rows: List<ApiUsageRow>,
        range: ApiUsageRange,
        firstMinute: Long,
        nowMinute: Long,
        now: Long,
    ): ApiProviderUsage {
        val endMinute = firstMinute + range.bucketCount.toLong() * range.bucketMinutes
        val resources = (provider.resources + rows.map { it.resource }).distinct()
        val sent = rows.filter { it.outcome.wasSent }
        val sentByResource = resources.associateWith { resource -> minuteCounts(sent.filter { it.resource == resource }) }
        val sentAll = minuteCounts(sent)

        val requests = rows.filter { it.minute in firstMinute until endMinute }
            .groupBy { Triple(((it.minute - firstMinute) / range.bucketMinutes).toInt(), it.resource, it.outcome) }
            .map { (key, group) -> ApiUsageCount(key.first, key.second, key.third, group.sumOf { it.requests }) }
            .sortedWith(compareBy({ it.bucket }, { it.resource }, { it.outcome }))

        fun series(
            limit: ApiLimit,
            resource: String?,
            counts: Map<Long, Int>,
        ) = ApiWindowSeries(limit.key, resource, ApiUsageWindows.peaks(counts, limit.windowMinutes, firstMinute, range.bucketMinutes, range.bucketCount))

        val windows = provider.limits.flatMap { limit ->
            if (limit.perResource) resources.map { series(limit, it, sentByResource.getValue(it)) } else listOf(series(limit, null, sentAll))
        }

        // The provider's own count, unless it's from a window that has since reset (Longbox's count is better then).
        val reported = try {
            provider.reporter?.reported().orEmpty().filter { (it.resetsAtEpochMillis ?: Long.MAX_VALUE) > now }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("{} usage report failed: {}", provider.id, e.javaClass.simpleName)
            emptyList()
        }

        fun estimated(
            limit: ApiLimit,
            resource: String?,
            counts: Map<Long, Int>,
        ): ApiLimitStatus {
            val used = ApiUsageWindows.usedAt(counts, limit.windowMinutes, nowMinute)
            return ApiLimitStatus(
                limitKey = limit.key,
                resource = resource,
                used = used,
                remaining = (limit.requests - used).coerceAtLeast(0),
                resetsAtEpochMillis = ApiUsageWindows.freesAt(counts, limit.windowMinutes, nowMinute)?.times(MINUTE_MILLIS),
                source = ApiUsageSource.ESTIMATED,
            )
        }

        val statuses = provider.limits.flatMap { limit ->
            if (limit.perResource) {
                resources.map { estimated(limit, it, sentByResource.getValue(it)) }
            } else {
                listOf(reported.forWindow(limit)?.let { reportedStatus(limit, it) } ?: estimated(limit, null, sentAll))
            }
        }
        return ApiProviderUsage(provider.id, resources, provider.limits, statuses, requests, windows)
    }

    private fun List<ReportedUsage>.forWindow(limit: ApiLimit): ReportedUsage? = firstOrNull { it.windowSeconds == limit.windowSeconds }

    private fun reportedStatus(
        limit: ApiLimit,
        reported: ReportedUsage,
    ) = ApiLimitStatus(
        limitKey = limit.key,
        resource = null,
        used = (reported.limit - reported.remaining).coerceAtLeast(0),
        remaining = reported.remaining.coerceAtLeast(0),
        resetsAtEpochMillis = reported.resetsAtEpochMillis,
        source = ApiUsageSource.REPORTED,
    )

    private fun minuteCounts(rows: List<ApiUsageRow>): Map<Long, Int> = rows.groupingBy { it.minute }.fold(0) { total, row -> total + row.requests }

    companion object {
        const val MINUTE_MILLIS = 60_000L
        private const val FLUSH_MILLIS = 30_000L
        private const val PRUNE_MILLIS = 3_600_000L
    }
}
