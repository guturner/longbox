package com.guturner.longbox.presentation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Lightweight in-memory ring buffer logger, accessible from any module.
 * Platforms inject [nowMillis] via [AppGraph] so timestamps are meaningful.
 * Thread-safe: [MutableStateFlow.update] uses compare-and-set.
 */
object AppLogger {
    var nowMillis: () -> Long = { 0L }

    private const val MAX = 500

    data class LogEntry(val millis: Long, val level: Char, val tag: String, val msg: String)

    private val _flow = MutableStateFlow<List<LogEntry>>(emptyList())
    val flow: StateFlow<List<LogEntry>> = _flow.asStateFlow()

    fun d(tag: String, msg: String) = append('D', tag, msg)
    fun i(tag: String, msg: String) = append('I', tag, msg)
    fun w(tag: String, msg: String) = append('W', tag, msg)
    fun e(tag: String, msg: String) = append('E', tag, msg)

    private fun append(level: Char, tag: String, msg: String) {
        val entry = LogEntry(nowMillis(), level, tag, msg)
        _flow.update { current ->
            if (current.size >= MAX) current.drop(1) + entry else current + entry
        }
    }
}
