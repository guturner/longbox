package com.guturner.longbox.presentation.debugging.views

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.debugging.entities.ClientEnvironment
import com.guturner.longbox.domain.debugging.entities.DebugDump
import com.guturner.longbox.domain.debugging.entities.DebugDumpArchive
import com.guturner.longbox.domain.debugging.entities.ServerDiagnostics
import com.guturner.longbox.domain.debugging.repositories.DebugDumpRepository
import com.guturner.longbox.domain.debugging.repositories.ServerDiagnosticsRepository
import com.guturner.longbox.domain.debugging.usecases.CreateDebugDumpUseCase
import com.guturner.longbox.presentation.debugging.constants.FileSaveResult
import com.guturner.longbox.presentation.debugging.states.DebugDumpState
import com.guturner.longbox.presentation.monitoring.FakeApiUsageRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class DebugDumpViewModelTest {
    private var packingFails = false

    private val vm = DebugDumpViewModel(
        CreateDebugDumpUseCase(
            MutableStateFlow(emptyList()),
            FakeApiUsageRepository(),
            object : ServerDiagnosticsRepository {
                override val serverUrl = "https://longbox.test"
                override suspend fun findDiagnostics(): Result<ServerDiagnostics> = Result.Failure(ApplicationError.Offline)
            },
            object : DebugDumpRepository {
                override suspend fun pack(dump: DebugDump): DebugDumpArchive =
                    if (packingFails) error("out of memory") else DebugDumpArchive("${dump.environment.platform}.zip", byteArrayOf(1))
            },
            nowMillis = { 0L },
        ),
    )

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun testItSaysHowSavingWent() {
        val outcomes = FileSaveResult.entries.associateWith { result ->
            vm.dump(ClientEnvironment("Web")) { result }
            vm.state.value
        }

        // Then: backing out isn't a failure
        assertEquals(
            mapOf(
                FileSaveResult.SAVED to DebugDumpState.Saved("Web.zip"),
                FileSaveResult.CANCELLED to DebugDumpState.Idle,
                FileSaveResult.FAILED to DebugDumpState.Failed,
            ),
            outcomes,
        )
    }

    @Test
    fun testOnlyOneIsMadeAtATime() {
        // Given: the user still choosing where the first goes
        val choice = CompletableDeferred<FileSaveResult>()
        var saves = 0
        val save: suspend (DebugDumpArchive) -> FileSaveResult = {
            saves++
            choice.await()
        }
        vm.dump(ClientEnvironment(), save)

        // When
        vm.dump(ClientEnvironment(), save)

        // Then
        assertEquals(DebugDumpState.Working, vm.state.value)
        assertEquals(1, saves)
        choice.complete(FileSaveResult.CANCELLED)
        assertEquals(DebugDumpState.Idle, vm.state.value)
    }

    @Test
    fun testADumpThatCannotBeMadeIsAFailure() {
        // Given
        packingFails = true

        // When
        vm.dump(ClientEnvironment()) { FileSaveResult.SAVED }

        // Then
        assertEquals(DebugDumpState.Failed, vm.state.value)
    }
}
