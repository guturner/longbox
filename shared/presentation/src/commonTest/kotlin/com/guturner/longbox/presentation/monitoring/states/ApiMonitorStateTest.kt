package com.guturner.longbox.presentation.monitoring.states

import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.domain.monitoring.constants.ApiUsageLevel
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.monitoring.MonitoringFixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ApiMonitorStateTest {

    private val ready = ApiMonitorState(report = Loadable.Ready(MonitoringFixtures.report()))

    @Test
    fun testTheFirstProviderAndLimitShowUntilOneIsPicked() {
        // Then
        assertEquals(IntegrationId.METRON, ready.providerUsage?.provider)
        assertEquals("burst", ready.limit?.key)
        assertEquals("sustained", ready.copy(limitKey = "sustained").limit?.key)
    }

    @Test
    fun testBarsStackEveryResourceAndOutcomeByDefault() {
        // When
        val chart = ready.chart!!

        // Then
        assertEquals(
            listOf(mapOf(ApiRequestOutcome.SUCCEEDED to 5), emptyMap(), mapOf(ApiRequestOutcome.SUCCEEDED to 17, ApiRequestOutcome.HELD_BACK to 3)),
            chart.bars,
        )
        assertEquals(listOf(5, 0, 17), chart.window)
        assertEquals("all resources", chart.windowScope)
        assertEquals(20, chart.maxValue)
        assertEquals(ApiUsageLevel.WARN, chart.peakLevel)
    }

    @Test
    fun testFiltersNarrowTheBars() {
        // When: series only, and held-back requests hidden
        val chart = ready.copy(resource = "series", outcomes = setOf(ApiRequestOutcome.SUCCEEDED)).chart!!

        // Then: the window is still all of Metron's, as Metron counts it
        assertEquals(listOf(mapOf(ApiRequestOutcome.SUCCEEDED to 1), emptyMap(), emptyMap()), chart.bars)
        assertEquals(listOf(5, 0, 17), chart.window)
    }

    @Test
    fun testAPerResourceLimitFollowsTheResourcePickedOrTheBusiest() {
        // Given
        val comicVine = ready.copy(provider = IntegrationId.COMICVINE)

        // Then
        assertEquals(listOf(100, 150, 185), comicVine.chart!!.window)
        assertEquals("the busiest resource", comicVine.chart!!.windowScope)
        assertEquals(listOf(0, 2, 2), comicVine.copy(resource = "story_arc").chart!!.window)
        assertEquals("story_arc", comicVine.copy(resource = "story_arc").chart!!.windowScope)
        assertEquals(ApiUsageLevel.BLOCK, comicVine.chart!!.peakLevel)
    }

    @Test
    fun testStatusesFollowTheResource() {
        // Given
        val comicVine = ready.copy(provider = IntegrationId.COMICVINE)

        // Then
        assertEquals(listOf("issue", "story_arc"), comicVine.statuses.map { it.resource })
        assertEquals(listOf("story_arc"), comicVine.copy(resource = "story_arc").statuses.map { it.resource })
        assertEquals(2, ready.copy(resource = "issue").statuses.size, "Metron's limits are across all resources")
    }

    @Test
    fun testABarsDetails() {
        // When
        val details = ready.chart!!.details(2)!!

        // Then
        assertEquals(1_800_000, details.startEpochMillis)
        assertEquals(2_700_000, details.endEpochMillis)
        assertEquals(20, details.total)
        assertEquals(17, details.windowPeak)
        assertEquals(ApiUsageLevel.WARN, details.level)
        assertNull(ready.chart!!.details(3))
    }

    @Test
    fun testNothingToChartBeforeAReport() {
        // Then
        assertNull(ApiMonitorState().chart)
        assertNull(ApiMonitorState().providerUsage)
        assertEquals(emptyList(), ApiMonitorState().statuses)
    }

    @Test
    fun testAProviderIsColouredByItsWorstLimit() {
        // Then
        assertEquals(ApiUsageLevel.WARN, MonitoringFixtures.metron.level)
        assertEquals(ApiUsageLevel.BLOCK, MonitoringFixtures.comicVine.level)
    }
}
