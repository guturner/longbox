package com.guturner.longbox.server.monitoring.services

import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.domain.monitoring.constants.ApiUsageRange
import com.guturner.longbox.domain.monitoring.constants.ApiUsageSource
import com.guturner.longbox.domain.monitoring.entities.ApiLimit
import com.guturner.longbox.domain.monitoring.entities.ApiUsageCount
import com.guturner.longbox.server.common.MonitoredProvider
import com.guturner.longbox.server.common.ReportedUsage
import com.guturner.longbox.server.monitoring.ports.ApiUsageRow
import com.guturner.longbox.server.monitoring.ports.ApiUsageStore
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ApiUsageServiceTest {

    /** Rows in memory; set [failing] to make every write throw. */
    private class MemoryStore : ApiUsageStore {
        val rows = mutableListOf<ApiUsageRow>()
        var failing = false
        var failingPrune = false
        var prunedBefore: Long? = null

        override suspend fun add(rows: List<ApiUsageRow>) {
            if (failing) error("database down")
            this.rows += rows
        }

        override suspend fun since(minute: Long) = rows.filter { it.minute >= minute }

        override suspend fun pruneBefore(minute: Long) {
            if (failingPrune) error("database down")
            prunedBefore = minute
            rows.removeAll { it.minute < minute }
        }
    }

    /** 2026-12-20 12:00 UTC, on an hour, in epoch minutes. */
    private val noon = 29_962_800L
    private var clock = noon * MINUTE
    private val store = MemoryStore()
    private val service = ApiUsageService(store) { clock }

    private val burst = ApiLimit("burst", requests = 20, windowSeconds = 60, warnAt = 16, blockAt = 18)
    private val sustained = ApiLimit("sustained", requests = 5_000, windowSeconds = 86_400, warnAt = 3_750, blockAt = 4_500)
    private val hourly = ApiLimit("hourly", requests = 200, windowSeconds = 3_600, warnAt = 150, blockAt = 180, perResource = true)

    private fun row(
        provider: IntegrationId,
        resource: String,
        minutesAgo: Long,
        requests: Int,
        outcome: ApiRequestOutcome = ApiRequestOutcome.SUCCEEDED,
    ) = ApiUsageRow(provider, resource, noon - minutesAgo, outcome, requests)

    @Test
    fun testRecordedRequestsReachTheStoreWhenFlushed() = runTest {
        // Given
        repeat(3) { service.record(IntegrationId.METRON, "issue", ApiRequestOutcome.SUCCEEDED) }
        service.record(IntegrationId.METRON, "issue", ApiRequestOutcome.HELD_BACK)

        // When
        service.flush()

        // Then: one row per minute and outcome, and nothing left to write
        assertEquals(
            setOf(
                ApiUsageRow(IntegrationId.METRON, "issue", noon, ApiRequestOutcome.SUCCEEDED, 3),
                ApiUsageRow(IntegrationId.METRON, "issue", noon, ApiRequestOutcome.HELD_BACK, 1),
            ),
            store.rows.toSet(),
        )
        service.flush()
        assertEquals(2, store.rows.size)
    }

    @Test
    fun testCountsAreKeptWhenTheDatabaseCantTakeThem() = runTest {
        // Given
        service.record(IntegrationId.METRON, "issue", ApiRequestOutcome.SUCCEEDED)
        store.failing = true

        // When
        service.flush()
        store.failing = false
        service.record(IntegrationId.METRON, "issue", ApiRequestOutcome.SUCCEEDED)
        service.flush()

        // Then
        assertEquals(listOf(ApiUsageRow(IntegrationId.METRON, "issue", noon, ApiRequestOutcome.SUCCEEDED, 2)), store.rows)
    }

    @Test
    fun testUnwrittenCountsShowInTheReportToo() = runTest {
        // Given: counted, not flushed yet
        service.monitor(listOf(MonitoredProvider(IntegrationId.METRON, listOf(burst))))
        repeat(5) { service.record(IntegrationId.METRON, "issue", ApiRequestOutcome.SUCCEEDED) }

        // When
        val metron = service.usage(ApiUsageRange.HOUR).providers.single()

        // Then
        assertEquals(5, metron.statuses.single().used)
        assertEquals(listOf(ApiUsageCount(59, "issue", ApiRequestOutcome.SUCCEEDED, 5)), metron.requests)
    }

    @Test
    fun testTheReportBucketsRequestsByResourceAndOutcome() = runTest {
        // Given: the day range has 96 bars of 15 minutes; the last starts at noon
        service.monitor(listOf(MonitoredProvider(IntegrationId.METRON, listOf(burst, sustained))))
        store.rows += row(IntegrationId.METRON, "issue", minutesAgo = 0, requests = 4)
        store.rows += row(IntegrationId.METRON, "issue", minutesAgo = 10, requests = 2, outcome = ApiRequestOutcome.RATE_LIMITED)
        store.rows += row(IntegrationId.METRON, "series", minutesAgo = 10, requests = 1)
        store.rows += row(IntegrationId.METRON, "issue", minutesAgo = 25 * 60, requests = 9) // before the range

        // When
        val report = service.usage(ApiUsageRange.DAY)

        // Then
        assertEquals(96, report.bucketStarts.size)
        assertEquals(noon * MINUTE, report.bucketStarts.last())
        assertEquals(clock, report.generatedAtEpochMillis)
        val metron = report.providers.single()
        assertEquals(listOf("issue", "series"), metron.resources)
        assertEquals(
            listOf(
                ApiUsageCount(94, "issue", ApiRequestOutcome.RATE_LIMITED, 2),
                ApiUsageCount(94, "series", ApiRequestOutcome.SUCCEEDED, 1),
                ApiUsageCount(95, "issue", ApiRequestOutcome.SUCCEEDED, 4),
            ),
            metron.requests,
        )
    }

    @Test
    fun testWindowsPeakAndCountFromBeforeTheRange() = runTest {
        // Given: 30 requests 23 hours ago, and 10 an hour ago
        service.monitor(listOf(MonitoredProvider(IntegrationId.METRON, listOf(burst, sustained))))
        store.rows += row(IntegrationId.METRON, "issue", minutesAgo = 23 * 60, requests = 30)
        store.rows += row(IntegrationId.METRON, "issue", minutesAgo = 60, requests = 10)

        // When
        val metron = service.usage(ApiUsageRange.DAY).providers.single()

        // Then: the burst window holds one minute's; the sustained window carries both all day
        val burstPeaks = metron.windows.single { it.limitKey == "burst" }.peaks
        val sustainedPeaks = metron.windows.single { it.limitKey == "sustained" }.peaks
        assertEquals(30, burstPeaks.max())
        assertEquals(40, sustainedPeaks.last())
        val now = metron.statuses.associateBy { it.limitKey }
        assertEquals(0, now.getValue("burst").used)
        assertEquals(40, now.getValue("sustained").used)
        assertEquals(4_960, now.getValue("sustained").remaining)
        assertEquals((noon - 23 * 60 + 24 * 60) * MINUTE, now.getValue("sustained").resetsAtEpochMillis)
        assertEquals(ApiUsageSource.ESTIMATED, now.getValue("sustained").source)
    }

    @Test
    fun testHeldBackRequestsDontCountAgainstLimits() = runTest {
        // Given
        service.monitor(listOf(MonitoredProvider(IntegrationId.METRON, listOf(burst))))
        store.rows += row(IntegrationId.METRON, "issue", minutesAgo = 0, requests = 18)
        store.rows += row(IntegrationId.METRON, "issue", minutesAgo = 0, requests = 7, outcome = ApiRequestOutcome.HELD_BACK)

        // When
        val metron = service.usage(ApiUsageRange.HOUR).providers.single()

        // Then: Metron never saw the 7, though the chart shows them
        assertEquals(18, metron.statuses.single().used)
        assertEquals(25, metron.requests.sumOf { it.count })
    }

    @Test
    fun testAPerResourceLimitHasAWindowAndAStatusForEachResource() = runTest {
        // Given: ComicVine's three resources, one of them busy
        service.monitor(listOf(MonitoredProvider(IntegrationId.COMICVINE, listOf(hourly), resources = listOf("issue", "story_arc", "story_arcs"))))
        store.rows += row(IntegrationId.COMICVINE, "issue", minutesAgo = 5, requests = 160)

        // When
        val comicVine = service.usage(ApiUsageRange.HOUR).providers.single()

        // Then
        assertEquals(listOf("issue", "story_arc", "story_arcs"), comicVine.windows.map { it.resource })
        val issue = comicVine.statuses.single { it.resource == "issue" }
        assertEquals(160, issue.used)
        assertEquals(com.guturner.longbox.domain.monitoring.constants.ApiUsageLevel.WARN, comicVine.levelOf(issue))
        assertEquals(0, comicVine.statuses.single { it.resource == "story_arc" }.used)
    }

    @Test
    fun testTheProvidersOwnCountWinsForItsWindow() = runTest {
        // Given: Metron says 3 of its 20 a minute are spent; it says nothing of the day
        val reported = ReportedUsage(windowSeconds = 60, limit = 20, remaining = 17, resetsAtEpochMillis = clock + 30_000)
        service.monitor(listOf(MonitoredProvider(IntegrationId.METRON, listOf(burst, sustained), reporter = { listOf(reported) })))
        store.rows += row(IntegrationId.METRON, "issue", minutesAgo = 0, requests = 1)

        // When
        val statuses = service.usage(ApiUsageRange.HOUR).providers.single().statuses.associateBy { it.limitKey }

        // Then
        assertEquals(3, statuses.getValue("burst").used)
        assertEquals(17, statuses.getValue("burst").remaining)
        assertEquals(clock + 30_000, statuses.getValue("burst").resetsAtEpochMillis)
        assertEquals(ApiUsageSource.REPORTED, statuses.getValue("burst").source)
        assertEquals(ApiUsageSource.ESTIMATED, statuses.getValue("sustained").source)
    }

    @Test
    fun testAReportFromAWindowThatHasResetIsIgnored() = runTest {
        // Given: Metron's last word was before its window reset
        val stale = ReportedUsage(windowSeconds = 60, limit = 20, remaining = 0, resetsAtEpochMillis = clock - 1)
        service.monitor(listOf(MonitoredProvider(IntegrationId.METRON, listOf(burst), reporter = { listOf(stale) })))

        // When
        val status = service.usage(ApiUsageRange.HOUR).providers.single().statuses.single()

        // Then
        assertEquals(ApiUsageSource.ESTIMATED, status.source)
        assertEquals(0, status.used)
        assertNull(status.resetsAtEpochMillis)
    }

    @Test
    fun testAReporterThatThrowsFallsBackToTheEstimate() = runTest {
        // Given
        service.monitor(listOf(MonitoredProvider(IntegrationId.EBAY, listOf(burst), reporter = { error("boom") })))

        // When
        val status = service.usage(ApiUsageRange.HOUR).providers.single().statuses.single()

        // Then
        assertEquals(ApiUsageSource.ESTIMATED, status.source)
    }

    @Test
    fun testPruningKeepsEightDays() = runTest {
        // Given
        store.rows += row(IntegrationId.METRON, "issue", minutesAgo = 9L * 24 * 60, requests = 1)
        store.rows += row(IntegrationId.METRON, "issue", minutesAgo = 7L * 24 * 60, requests = 1)

        // When
        service.prune()

        // Then
        assertEquals(noon - ApiUsageRange.RETENTION_MINUTES, store.prunedBefore)
        assertEquals(1, store.rows.size)
        assertTrue(service.monitored.isEmpty())
    }

    private companion object {
        const val MINUTE = 60_000L
    }

    @Test
    fun testOnceStartedCountsAreSavedAndOldOnesForgottenOnTheirOwn() = runTest {
        // Given
        val job = service.start(this, flushEveryMillis = 30_000)
        store.rows += row(IntegrationId.METRON, "issue", minutesAgo = 9L * 24 * 60, requests = 1)
        service.record(IntegrationId.METRON, "issue", ApiRequestOutcome.SUCCEEDED)

        // When
        advanceTimeBy(30_001)

        // Then
        assertEquals(listOf(noon), store.rows.map { it.minute })

        // When: one more just before the server stops
        service.record(IntegrationId.METRON, "arc", ApiRequestOutcome.SUCCEEDED)
        job.cancelAndJoin()

        // Then: a last save on the way out
        assertEquals(listOf("issue", "arc"), store.rows.map { it.resource })
    }

    @Test
    fun testAPruneThatFailsDoesntStopTheSaving() = runTest {
        // Given
        store.failingPrune = true
        val job = service.start(this, flushEveryMillis = 30_000)
        service.record(IntegrationId.METRON, "issue", ApiRequestOutcome.SUCCEEDED)
        advanceTimeBy(30_001)

        // When
        service.record(IntegrationId.METRON, "arc", ApiRequestOutcome.SUCCEEDED)
        advanceTimeBy(30_000)
        job.cancelAndJoin()

        // Then
        assertEquals(listOf("issue", "arc"), store.rows.map { it.resource })
    }
}
