package com.guturner.longbox.presentation.monitoring.views

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.domain.monitoring.constants.ApiUsageRange
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.toUiMessage
import com.guturner.longbox.presentation.monitoring.FakeApiUsageRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ApiMonitorViewModelTest {

    private val repository = FakeApiUsageRepository()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun testTheLastDayLoadsAtOnce() = runTest {
        // When
        val vm = ApiMonitorViewModel(repository)

        // Then
        assertEquals(listOf(ApiUsageRange.DAY), repository.asked)
        assertIs<Loadable.Ready<*>>(vm.state.value.report)
    }

    @Test
    fun testAnotherRangeFetchesAgainAndClearsThePickedBar() = runTest {
        // Given
        val vm = ApiMonitorViewModel(repository)
        vm.selectBucket(1)

        // When
        vm.setRange(ApiUsageRange.WEEK)
        vm.setRange(ApiUsageRange.WEEK)

        // Then: once
        assertEquals(listOf(ApiUsageRange.DAY, ApiUsageRange.WEEK), repository.asked)
        assertNull(vm.state.value.selectedBucket)
        assertEquals(ApiUsageRange.WEEK, (vm.state.value.report as Loadable.Ready).value.range)
    }

    @Test
    fun testFiltersWorkWithoutFetching() = runTest {
        // Given
        val vm = ApiMonitorViewModel(repository)

        // When
        vm.selectProvider(IntegrationId.COMICVINE)
        vm.selectResource("story_arc")
        vm.toggleOutcome(ApiRequestOutcome.HELD_BACK)

        // Then
        assertEquals(1, repository.asked.size)
        val state = vm.state.value
        assertEquals(IntegrationId.COMICVINE, state.providerUsage?.provider)
        assertEquals("story_arc", state.resource)
        assertTrue(ApiRequestOutcome.HELD_BACK !in state.outcomes)
    }

    @Test
    fun testAnotherProviderStartsFromItsOwnLimitAndAllResources() = runTest {
        // Given
        val vm = ApiMonitorViewModel(repository)
        vm.selectLimit("sustained")
        vm.selectResource("series")

        // When
        vm.selectProvider(IntegrationId.COMICVINE)

        // Then
        assertEquals("hourly", vm.state.value.limit?.key)
        assertNull(vm.state.value.resource)
    }

    @Test
    fun testTheLastOutcomeShownStaysShown() = runTest {
        // Given
        val vm = ApiMonitorViewModel(repository)

        // When
        ApiRequestOutcome.entries.forEach(vm::toggleOutcome)

        // Then
        assertEquals(setOf(ApiRequestOutcome.HELD_BACK), vm.state.value.outcomes)
    }

    @Test
    fun testOnlyARealBarCanBePicked() = runTest {
        // Given
        val vm = ApiMonitorViewModel(repository)

        // When / Then
        vm.selectBucket(2)
        assertEquals(2, vm.state.value.selectedBucket)
        vm.selectBucket(3)
        assertNull(vm.state.value.selectedBucket)
    }

    @Test
    fun testARefreshKeepsTheChartUpWhileItLoads() = runTest {
        // Given
        val vm = ApiMonitorViewModel(repository)
        val gate = CompletableDeferred<Unit>()
        repository.gate = gate

        // When
        vm.refresh()

        // Then
        assertTrue(vm.state.value.isRefreshing)
        assertIs<Loadable.Ready<*>>(vm.state.value.report)
        gate.complete(Unit)
        assertEquals(false, vm.state.value.isRefreshing)
    }

    @Test
    fun testAFailedRefreshKeepsTheLastChartAndSaysWhy() = runTest {
        // Given
        val vm = ApiMonitorViewModel(repository)
        repository.failWith(ApplicationError.Offline)

        // When
        vm.refresh()

        // Then
        assertIs<Loadable.Ready<*>>(vm.state.value.report)
        assertEquals(ApplicationError.Offline.toUiMessage(), vm.state.value.refreshError)
    }

    @Test
    fun testAFirstLoadThatFailsCanBeTriedAgain() = runTest {
        // Given
        repository.failWith(ApplicationError.Offline)
        val vm = ApiMonitorViewModel(repository)
        assertIs<Loadable.Failed>(vm.state.value.report)

        // When: the same range again
        repository.answer = { com.guturner.longbox.domain.common.Result.Success(com.guturner.longbox.presentation.monitoring.MonitoringFixtures.report(it)) }
        vm.setRange(ApiUsageRange.DAY)

        // Then
        assertIs<Loadable.Ready<*>>(vm.state.value.report)
    }

    @Test
    fun testChoosingTheProviderAlreadyShownKeepsItsFilters() = runTest {
        // Given
        val vm = ApiMonitorViewModel(repository)
        val shown = vm.state.value.providers.first().provider
        vm.selectProvider(shown)
        vm.selectBucket(1)

        // When
        vm.selectProvider(shown)

        // Then
        assertEquals(1, vm.state.value.selectedBucket)
        vm.selectBucket(null)
        assertNull(vm.state.value.selectedBucket)
    }
}
