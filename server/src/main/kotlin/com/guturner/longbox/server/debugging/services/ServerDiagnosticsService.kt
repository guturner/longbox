package com.guturner.longbox.server.debugging.services

import com.guturner.longbox.domain.debugging.entities.DatabaseDiagnostics
import com.guturner.longbox.domain.debugging.entities.IntegrationDiagnostics
import com.guturner.longbox.domain.debugging.entities.ServerDiagnostics

/**
 * How the server is doing, for the apps' debug dumps (#155). It only gathers what [ServerDiagnostics] names; the
 * configuration, the environment and the log hold secrets, so nothing is copied from them.
 */
class ServerDiagnosticsService(
    private val database: suspend () -> DatabaseDiagnostics,
    private val integrations: () -> List<IntegrationDiagnostics>,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val runtime: Runtime = Runtime.getRuntime(),
) {
    private val startedAt = nowMillis()

    suspend fun diagnose() = ServerDiagnostics(
        generatedAtEpochMillis = nowMillis(),
        startedAtEpochMillis = startedAt,
        memoryUsedMegabytes = (runtime.totalMemory() - runtime.freeMemory()) / BYTES_PER_MEGABYTE,
        memoryMaxMegabytes = runtime.maxMemory() / BYTES_PER_MEGABYTE,
        database = database(),
        integrations = integrations(),
    )

    private companion object {
        const val BYTES_PER_MEGABYTE = 1_048_576L
    }
}
