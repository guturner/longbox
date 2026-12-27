package com.guturner.longbox.presentation.logging.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.logging.entities.AppLoggerEntry
import com.guturner.longbox.presentation.logging.states.LogsState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** The app's log as it's written, narrowed by a plain text search (#155). */
class LogsViewModel(private val log: StateFlow<List<AppLoggerEntry>>) : ViewModel() {
    private val query = MutableStateFlow("")

    val state: StateFlow<LogsState> = combine(log, query, LogsState::of)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MILLIS), LogsState.of(log.value, ""))

    fun search(text: String) {
        query.value = text
    }

    private companion object {
        const val STOP_MILLIS = 5_000L
    }
}
