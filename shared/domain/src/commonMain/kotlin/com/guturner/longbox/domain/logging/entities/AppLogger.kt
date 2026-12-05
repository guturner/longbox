package com.guturner.longbox.domain.logging.entities

import com.guturner.longbox.domain.logging.constants.MAX_LOG_ENTRIES
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Lightweight in-memory ring buffer logger, accessible from any module.
 * Platforms inject [nowMillis] via [AppGraph] so timestamps are meaningful.
 * Thread-safe: [update] uses compare-and-set.
 */
object AppLogger {
    var nowMillis: () -> Long = { 0L }

    private val _logEntryFlow = MutableStateFlow<List<AppLoggerEntry>>(emptyList())
    val logEntryFlow: StateFlow<List<AppLoggerEntry>> = _logEntryFlow.asStateFlow()

    fun debug(
        tag: String,
        message: String,
    ) = append('D', tag, message)
    fun info(
        tag: String,
        message: String,
    ) = append('I', tag, message)
    fun warn(
        tag: String,
        message: String,
    ) = append('W', tag, message)
    fun error(
        tag: String,
        message: String,
    ) = append('E', tag, message)

    private fun append(
        logLevel: Char,
        tag: String,
        message: String,
    ) {
        val entry = AppLoggerEntry(nowMillis(), logLevel, tag, message)
        _logEntryFlow.update { current ->
            if (current.size >= MAX_LOG_ENTRIES) current.drop(1) + entry else current + entry
        }
    }
}
