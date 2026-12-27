package com.guturner.longbox.domain.logging.entities

import com.guturner.longbox.domain.logging.constants.MAX_LOG_ENTRIES
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Lightweight in-memory ring buffer logger, accessible from any module.
 * Platforms inject [nowMillis] via [AppGraph] so timestamps are meaningful.
 * Never pass it a token, password or cookie: what's logged is shown, copied and saved in debug dumps (#155).
 * Thread-safe: [update] uses compare-and-set.
 */
object AppLogger {
    var nowMillis: () -> Long = { 0L }

    private val _logEntryFlow = MutableStateFlow<List<AppLoggerEntry>>(emptyList())
    val logEntryFlow: StateFlow<List<AppLoggerEntry>> = _logEntryFlow.asStateFlow()

    fun debug(
        tag: String,
        message: String,
        fields: Map<String, String> = emptyMap(),
        apiCall: LoggedApiCall? = null,
    ) = append('D', tag, message, fields, apiCall)

    fun info(
        tag: String,
        message: String,
        fields: Map<String, String> = emptyMap(),
        apiCall: LoggedApiCall? = null,
    ) = append('I', tag, message, fields, apiCall)

    fun warn(
        tag: String,
        message: String,
        fields: Map<String, String> = emptyMap(),
        apiCall: LoggedApiCall? = null,
    ) = append('W', tag, message, fields, apiCall)

    fun error(
        tag: String,
        message: String,
        fields: Map<String, String> = emptyMap(),
        apiCall: LoggedApiCall? = null,
    ) = append('E', tag, message, fields, apiCall)

    private fun append(
        logLevel: Char,
        tag: String,
        message: String,
        fields: Map<String, String>,
        apiCall: LoggedApiCall?,
    ) {
        val entry = AppLoggerEntry(nowMillis(), logLevel, tag, message, fields, apiCall)
        _logEntryFlow.update { current ->
            val numbered = entry.copy(id = (current.lastOrNull()?.id ?: 0) + 1)
            if (current.size >= MAX_LOG_ENTRIES) current.drop(1) + numbered else current + numbered
        }
    }
}
