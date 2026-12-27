package com.guturner.longbox.presentation.debugging.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.debugging.entities.ClientEnvironment
import com.guturner.longbox.domain.debugging.entities.DebugDumpArchive
import com.guturner.longbox.domain.debugging.usecases.CreateDebugDumpUseCase
import com.guturner.longbox.presentation.debugging.constants.FileSaveResult
import com.guturner.longbox.presentation.debugging.states.DebugDumpState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Makes a debug dump and hands it to the platform to save (#155). It carries on if Settings is closed meanwhile. */
class DebugDumpViewModel(private val createDebugDump: CreateDebugDumpUseCase) : ViewModel() {
    private val mutableState = MutableStateFlow<DebugDumpState>(DebugDumpState.Idle)
    val state: StateFlow<DebugDumpState> = mutableState.asStateFlow()

    /** One at a time: does nothing while the last is still being made or saved. */
    fun dump(
        environment: ClientEnvironment,
        save: suspend (DebugDumpArchive) -> FileSaveResult,
    ) {
        if (mutableState.value == DebugDumpState.Working) return
        mutableState.value = DebugDumpState.Working
        viewModelScope.launch {
            mutableState.value = try {
                val archive = createDebugDump(environment)
                when (save(archive)) {
                    FileSaveResult.SAVED -> DebugDumpState.Saved(archive.fileName)
                    FileSaveResult.CANCELLED -> DebugDumpState.Idle
                    FileSaveResult.FAILED -> DebugDumpState.Failed
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                DebugDumpState.Failed
            }
        }
    }
}
