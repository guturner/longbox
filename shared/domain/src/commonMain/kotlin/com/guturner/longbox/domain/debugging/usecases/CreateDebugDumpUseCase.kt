package com.guturner.longbox.domain.debugging.usecases

import com.guturner.longbox.domain.debugging.entities.ClientEnvironment
import com.guturner.longbox.domain.debugging.entities.DebugDump
import com.guturner.longbox.domain.debugging.entities.DebugDumpArchive
import com.guturner.longbox.domain.debugging.repositories.DebugDumpRepository
import com.guturner.longbox.domain.debugging.repositories.ServerDiagnosticsRepository
import com.guturner.longbox.domain.logging.entities.AppLoggerEntry
import com.guturner.longbox.domain.monitoring.constants.ApiUsageRange
import com.guturner.longbox.domain.monitoring.repositories.ApiUsageRepository
import kotlinx.coroutines.flow.StateFlow

/**
 * Gathers the last hour of the app's log, the API Monitor's report and the server's diagnostics into one file (#155).
 * A server that can't be asked is no reason to fail, since that may be the very problem: the dump says why instead.
 */
class CreateDebugDumpUseCase(
    private val logEntries: StateFlow<List<AppLoggerEntry>>,
    private val apiUsage: ApiUsageRepository,
    private val serverDiagnostics: ServerDiagnosticsRepository,
    private val dumps: DebugDumpRepository,
    private val nowMillis: () -> Long,
) {
    suspend operator fun invoke(environment: ClientEnvironment): DebugDumpArchive {
        val server = serverDiagnostics.findDiagnostics()
        val usage = apiUsage.findUsage(ApiUsageRange.HOUR)
        // The log last, so what those two requests ran into is in it.
        val now = nowMillis()
        val log = logEntries.value
        val windowStart = now - DebugDump.WINDOW_MILLIS
        return dumps.pack(
            DebugDump(
                createdAtEpochMillis = now,
                environment = environment,
                serverUrl = serverDiagnostics.serverUrl,
                entries = log.filter { it.addedAtEpochMillis >= windowStart },
                startsLate = log.none { it.addedAtEpochMillis < windowStart },
                usage = usage,
                server = server,
            ),
        )
    }
}
