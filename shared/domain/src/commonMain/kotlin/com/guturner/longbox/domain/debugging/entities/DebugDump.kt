package com.guturner.longbox.domain.debugging.entities

import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.logging.entities.AppLoggerEntry
import com.guturner.longbox.domain.monitoring.entities.ApiUsageReport

/** Everything a debug dump saves (#155): the last [WINDOW_MINUTES] minutes of the app's log, and what the server says. */
data class DebugDump(
    val createdAtEpochMillis: Long,
    val environment: ClientEnvironment,
    val serverUrl: String,
    /** From the window only, oldest first. */
    val entries: List<AppLoggerEntry>,
    /** The oldest entry in the log is inside the window: the app started, or the log filled up, less than an hour ago. */
    val startsLate: Boolean,
    val usage: Result<ApiUsageReport>,
    val server: Result<ServerDiagnostics>,
) {
    val windowStartEpochMillis: Long get() = createdAtEpochMillis - WINDOW_MILLIS

    companion object {
        const val WINDOW_MINUTES = 60
        const val WINDOW_MILLIS = WINDOW_MINUTES * 60_000L
    }
}

/** A dump ready to save. */
class DebugDumpArchive(
    val fileName: String,
    val bytes: ByteArray,
)
