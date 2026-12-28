package com.guturner.longbox.ui.monitoring

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.domain.monitoring.constants.ApiUsageRange
import com.guturner.longbox.domain.monitoring.constants.ApiUsageSource
import com.guturner.longbox.domain.monitoring.entities.ApiLimit
import com.guturner.longbox.domain.monitoring.entities.ApiLimitStatus
import com.guturner.longbox.domain.monitoring.entities.ApiProviderUsage
import com.guturner.longbox.domain.monitoring.entities.ApiUsageCount
import com.guturner.longbox.domain.monitoring.entities.ApiUsageReport
import com.guturner.longbox.domain.monitoring.entities.ApiWindowSeries
import com.guturner.longbox.domain.monitoring.repositories.ApiUsageRepository
import com.guturner.longbox.presentation.monitoring.views.ApiMonitorViewModel
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.PlatformServices
import com.guturner.longbox.ui.ScannerContent
import com.guturner.longbox.ui.monitoring.ApiMonitorScreen
import com.guturner.longbox.ui.navigation.NavigationActions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Settings → Debug Tools → API Monitor (FEAT-40, #155). */
@OptIn(ExperimentalTestApi::class)
class ApiMonitorScreenTest {

    private val burst = ApiLimit("burst", 20, 60, warnAt = 16, blockAt = 18)
    private val hourly = ApiLimit("hourly", 200, 3_600, warnAt = 150, blockAt = 180, perResource = true)

    private val report = ApiUsageReport(
        range = ApiUsageRange.HOUR,
        bucketStarts = listOf(0L, 60_000L, 120_000L, 180_000L),
        providers = listOf(
            ApiProviderUsage(
                IntegrationId.METRON,
                resources = listOf("issue"),
                limits = listOf(burst),
                statuses = listOf(
                    ApiLimitStatus("burst", null, used = 17, remaining = 3, resetsAtEpochMillis = 240_000 + 40_000, source = ApiUsageSource.REPORTED),
                ),
                requests = listOf(ApiUsageCount(3, "issue", ApiRequestOutcome.SUCCEEDED, 17), ApiUsageCount(3, "issue", ApiRequestOutcome.HELD_BACK, 2)),
                windows = listOf(ApiWindowSeries("burst", null, listOf(0, 0, 0, 17))),
            ),
            ApiProviderUsage(
                IntegrationId.COMICVINE,
                resources = listOf("issue", "story_arc"),
                limits = listOf(hourly),
                statuses = listOf(
                    ApiLimitStatus("hourly", "issue", 12, 188, null, ApiUsageSource.ESTIMATED),
                    ApiLimitStatus("hourly", "story_arc", 0, 200, null, ApiUsageSource.ESTIMATED),
                ),
                requests = emptyList(),
                windows = listOf(ApiWindowSeries("hourly", "issue", listOf(0, 4, 8, 12)), ApiWindowSeries("hourly", "story_arc", listOf(0, 0, 0, 0))),
            ),
        ),
        generatedAtEpochMillis = 240_000,
    )

    private var answer: Result<ApiUsageReport> = Result.Success(report)
    private val asked = mutableListOf<ApiUsageRange>()
    private val repository = object : ApiUsageRepository {
        override suspend fun findUsage(range: ApiUsageRange): Result<ApiUsageReport> {
            asked += range
            return answer
        }
    }

    private val platform = object : PlatformServices {
        override suspend fun openSignIn(pageFor: suspend (returnTo: String) -> String?): String? = null

        override val scanner: ScannerContent? = null
    }

    private fun ComposeUiTest.showMonitor(viewModel: ApiMonitorViewModel) = setContent {
        CompositionLocalProvider(LocalPlatform provides platform) {
            ApiMonitorScreen(viewModel, NavigationActions(onBack = {}, onGoHome = {}, onOpenSettings = {}, onOpenMenuItem = {}))
        }
    }

    @Test
    fun testTheChosenLimitShowsWithItsThresholds() = runComposeUiTest {
        // Given
        val vm = ApiMonitorViewModel(repository)

        // When
        showMonitor(vm)

        // Then: thresholds as read-only labels, and the card says who counted
        onNodeWithText("Warn at 16").assertExists()
        onNodeWithText("Block at 18").assertExists()
        onNodeWithText("17 of 20").assertExists()
        onNodeWithTag("limit-burst-all").assertExists()
        onNodeWithText("Reported by the provider", substring = true).assertTextContains("frees up in 40 s", substring = true)
        onNodeWithText("can't be changed here", substring = true).assertExists()
    }

    @Test
    fun testTappingABarShowsItsNumbers() = runComposeUiTest {
        // Given
        val vm = ApiMonitorViewModel(repository)
        showMonitor(vm)
        onNodeWithTag(REQUESTS_POPUP_TAG).assertDoesNotExist()

        // When: the last of four bars
        onNodeWithTag(REQUESTS_CHART_TAG).performTouchInput { click(centerRight.copy(x = centerRight.x - 2f)) }

        // Then
        assertEquals(3, vm.state.value.selectedBucket)
        onNodeWithTag(REQUESTS_POPUP_TAG).assertTextContains("1 min ago, for 1 min\n19 requests\nSucceeded 17\nHeld back 2")
        onNodeWithTag(WINDOW_POPUP_TAG).assertTextContains("1 min ago, for 1 min\nPeaked at 17 of 20")
    }

    @Test
    fun testPointingWithAMouseShowsABarsNumbersToo() = runComposeUiTest {
        // Given
        val vm = ApiMonitorViewModel(repository)
        showMonitor(vm)

        // When
        onNodeWithTag(WINDOW_CHART_TAG).performMouseInput { moveTo(centerLeft.copy(x = 2f)) }

        // Then
        assertEquals(0, vm.state.value.selectedBucket)
        onNodeWithTag(WINDOW_POPUP_TAG).assertExists()

        // When: the mouse leaves
        onNodeWithTag(WINDOW_CHART_TAG).performMouseInput { moveTo(topCenter.copy(y = -30f)) }

        // Then
        assertNull(vm.state.value.selectedBucket)
        onNodeWithTag(WINDOW_POPUP_TAG).assertDoesNotExist()
    }

    @Test
    fun testThePopupStaysOnItsGraph() = runComposeUiTest {
        // Given
        val vm = ApiMonitorViewModel(repository)
        showMonitor(vm)

        // When: each bar in turn, the edges included
        for (bar in 0..3) {
            runOnIdle { vm.selectBucket(bar) }

            // Then
            for ((popup, chart) in listOf(WINDOW_POPUP_TAG to WINDOW_CHART_TAG, REQUESTS_POPUP_TAG to REQUESTS_CHART_TAG)) {
                val card = onNodeWithTag(popup).getUnclippedBoundsInRoot()
                val graph = onNodeWithTag(chart).getUnclippedBoundsInRoot()
                assertTrue(card.left >= graph.left && card.right <= graph.right && card.top >= graph.top && card.bottom <= graph.bottom, "$popup, bar $bar")
            }
        }
    }

    @Test
    fun testThePopupIsAboveItsPointOrBesideItNearTheTop() {
        // Given
        val popup = IntSize(100, 40)
        val chart = IntSize(400, 160)

        // Then: above and centred, held in at the edges
        assertEquals(IntOffset(150, 50), popupPosition(IntOffset(200, 100), popup, chart, gap = 10))
        assertEquals(IntOffset(0, 50), popupPosition(IntOffset(5, 100), popup, chart, gap = 10))
        assertEquals(IntOffset(300, 50), popupPosition(IntOffset(395, 100), popup, chart, gap = 10))
        // No room above: to the right, or the left where the right runs out
        assertEquals(IntOffset(210, 0), popupPosition(IntOffset(200, 10), popup, chart, gap = 10))
        assertEquals(IntOffset(240, 10), popupPosition(IntOffset(350, 30), popup, chart, gap = 10))
    }

    @Test
    fun testTheProviderAndTheRangesShareALineOnAPhoneToo() {
        for (width in listOf(360.dp, 1000.dp)) {
            runComposeUiTest {
                // Given
                val vm = ApiMonitorViewModel(repository)
                setContent {
                    CompositionLocalProvider(LocalPlatform provides platform) { ApiMonitorContent(vm.state.value, vm, Modifier.width(width)) }
                }

                // Then
                val picker = onNodeWithTag(PROVIDER_PICKER_TAG).getUnclippedBoundsInRoot()
                val ranges = ApiUsageRange.entries.map { onNodeWithContentDescription(it.label).getUnclippedBoundsInRoot() }
                ranges.forEach { assertTrue(it.top < picker.bottom && it.bottom > picker.top, "$width") }
                assertTrue(picker.right <= ranges.first().left && ranges.last().right <= width, "$width")
            }
        }
    }

    @Test
    fun testFiltersChangeWhatsShown() = runComposeUiTest {
        // Given
        val vm = ApiMonitorViewModel(repository)
        showMonitor(vm)

        // When: ComicVine, then one of its resources, then a range
        onNodeWithTag(PROVIDER_PICKER_TAG).performClick()
        onNodeWithText("ComicVine").performClick()
        onNodeWithText("story_arc").performClick()
        onNodeWithContentDescription("Last 7 days").performClick()

        // Then: the new range is fetched on the main thread, so wait for it
        waitUntil(timeoutMillis = 5_000) { asked.size == 2 }
        assertEquals(IntegrationId.COMICVINE, vm.state.value.providerUsage?.provider)
        assertEquals("story_arc", vm.state.value.resource)
        assertEquals(listOf(ApiUsageRange.DAY, ApiUsageRange.WEEK), asked)
    }

    @Test
    fun testAnOutcomeCanBeHidden() = runComposeUiTest {
        // Given
        val vm = ApiMonitorViewModel(repository)
        showMonitor(vm)

        // When
        onNodeWithText("Held back").performClick()

        // Then
        assertEquals(mapOf(ApiRequestOutcome.SUCCEEDED to 17), vm.state.value.chart?.bars?.last())
    }

    @Test
    fun testAFailedLoadCanBeTriedAgain() = runComposeUiTest {
        // Given
        answer = Result.Failure(ApplicationError.Offline)
        val vm = ApiMonitorViewModel(repository)
        showMonitor(vm)

        // When
        answer = Result.Success(report)
        onNodeWithText("Try again").performClick()

        // Then
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("17 of 20").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun testWhichBarAPointIsIn() {
        // Then
        assertEquals(0, barAt(0f, 100f, 4))
        assertEquals(3, barAt(99f, 100f, 4))
        assertNull(barAt(100f, 100f, 4))
        assertNull(barAt(-1f, 100f, 4))
        assertNull(barAt(10f, 100f, 0))
    }

    /** [report] with the usual thresholds for Metron's day beside its minute, and [used] of the minute gone. */
    private fun metronAt(used: Int) = report.copy(
        providers = report.providers.take(1).map {
            it.copy(
                limits = listOf(burst, burst.copy(key = "sustained", requests = 5_000, windowSeconds = 86_400, warnAt = 3_750, blockAt = 4_500)),
                statuses = it.statuses.map { status -> status.copy(used = used, remaining = burst.requests - used, resetsAtEpochMillis = null) },
                windows = it.windows + ApiWindowSeries("sustained", null, listOf(100, 200, 300, 400)),
            )
        },
    )

    @Test
    fun testEitherOfAProvidersLimitsCanBeCharted() = runComposeUiTest {
        // Given: at its block threshold
        answer = Result.Success(metronAt(used = 19))
        val vm = ApiMonitorViewModel(repository)
        showMonitor(vm)
        onNodeWithText("19 of 20").assertExists()

        // When
        onNodeWithText("sustained", substring = true).performClick()
        onNodeWithTag(REQUESTS_CHART_TAG).performTouchInput { click(centerRight.copy(x = centerRight.x - 2f)) }

        // Then
        onNodeWithText("Sustained window", substring = true).assertExists()
        onNodeWithTag(WINDOW_POPUP_TAG).assertTextContains("Peaked at 400 of 5000", substring = true)
    }

    @Test
    fun testARefreshThatFailsKeepsTheChartUp() = runComposeUiTest {
        // Given
        showMonitor(ApiMonitorViewModel(repository).also { it.setRange(ApiUsageRange.HOUR) })
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("17 of 20").fetchSemanticsNodes().isNotEmpty() }
        answer = Result.Failure(ApplicationError.Offline)

        // When
        onNodeWithContentDescription("Refresh").performClick()

        // Then
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("Couldn't refresh:", substring = true).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("17 of 20").assertExists()
    }

    @Test
    fun testWithNothingSwitchedOnThereIsNothingToMonitor() = runComposeUiTest {
        // Given
        answer = Result.Success(report.copy(providers = emptyList()))

        // When
        showMonitor(ApiMonitorViewModel(repository))

        // Then
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("No outside APIs are switched on.").fetchSemanticsNodes().isNotEmpty() }
    }
}
