package com.guturner.longbox.presentation.debugging.states

/** Settings → Debug Tools → Debug Dump (#155). */
sealed interface DebugDumpState {
    data object Idle : DebugDumpState

    data object Working : DebugDumpState

    data class Saved(val fileName: String) : DebugDumpState

    data object Failed : DebugDumpState
}
