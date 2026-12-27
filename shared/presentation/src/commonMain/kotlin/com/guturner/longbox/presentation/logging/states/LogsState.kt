package com.guturner.longbox.presentation.logging.states

import com.guturner.longbox.domain.logging.entities.AppLoggerEntry

/** The Logs page (#155): the entries [query] matches, newest first, out of [total]. */
data class LogsState(
    val query: String = "",
    val entries: List<AppLoggerEntry> = emptyList(),
    val total: Int = 0,
) {
    companion object {
        fun of(
            log: List<AppLoggerEntry>,
            query: String,
        ) = LogsState(query, log.filter { it.contains(query) }.asReversed(), log.size)
    }
}
