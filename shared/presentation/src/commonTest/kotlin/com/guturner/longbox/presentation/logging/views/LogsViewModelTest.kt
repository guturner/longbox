package com.guturner.longbox.presentation.logging.views

import com.guturner.longbox.domain.logging.entities.AppLoggerEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class LogsViewModelTest {
    private fun entry(
        id: Long,
        message: String,
    ) = AppLoggerEntry(id, 'I', "TEST", message, id = id)

    private val log = MutableStateFlow(listOf(entry(1, "first"), entry(2, "second")))

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun testTheLogShowsNewestFirstAndKeepsUp() = runTest {
        // Given
        val vm = LogsViewModel(log)
        assertEquals(listOf("second", "first"), vm.state.value.entries.map { it.message })
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }

        // When
        log.value += entry(3, "third")

        // Then
        assertEquals(listOf("third", "second", "first"), vm.state.value.entries.map { it.message })
    }

    @Test
    fun testSearchingNarrowsItAndClearingBringsItBack() = runTest {
        // Given
        val vm = LogsViewModel(log)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }

        // When
        vm.search("FIRST")

        // Then
        assertEquals(listOf("first"), vm.state.value.entries.map { it.message })
        assertEquals(2, vm.state.value.total)

        // When
        vm.search("")

        // Then
        assertEquals(2, vm.state.value.entries.size)
    }

    @Test
    fun testAnOpenEntryOutlivesTheLogDroppingIt() {
        // Given
        val vm = LogEntryViewModel(1, log)

        // When
        log.value = emptyList()

        // Then
        assertEquals("first", vm.entry?.message)
        assertNull(LogEntryViewModel(1, log).entry)
    }
}
