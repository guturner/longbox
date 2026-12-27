package com.guturner.longbox.contract.debugging.mappers

import com.guturner.longbox.contract.debugging.dtos.DatabaseDiagnosticsDto
import com.guturner.longbox.contract.debugging.dtos.IntegrationDiagnosticsDto
import com.guturner.longbox.contract.debugging.dtos.ServerDiagnosticsResponse
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.debugging.constants.IntegrationStatus
import com.guturner.longbox.domain.debugging.entities.DatabaseDiagnostics
import com.guturner.longbox.domain.debugging.entities.IntegrationDiagnostics
import com.guturner.longbox.domain.debugging.entities.ServerDiagnostics

/** The server's diagnostics on the wire (#155). An integration or status this app doesn't know is left out. */
object ServerDiagnosticsMapper {
    fun asServerDiagnosticsResponse(diagnostics: ServerDiagnostics) = ServerDiagnosticsResponse(
        generatedAt = diagnostics.generatedAtEpochMillis,
        startedAt = diagnostics.startedAtEpochMillis,
        memoryUsedMegabytes = diagnostics.memoryUsedMegabytes,
        memoryMaxMegabytes = diagnostics.memoryMaxMegabytes,
        database = diagnostics.database.let {
            DatabaseDiagnosticsDto(
                reachable = it.isReachable,
                responseMillis = it.responseMillis,
                schemaVersion = it.schemaVersion,
                activeConnections = it.activeConnections,
                idleConnections = it.idleConnections,
                waitingRequests = it.waitingRequests,
                maxConnections = it.maxConnections,
            )
        },
        integrations = diagnostics.integrations.map { IntegrationDiagnosticsDto(it.id.value, it.status.name, it.detail, it.jobs) },
    )

    fun asServerDiagnostics(dto: ServerDiagnosticsResponse) = ServerDiagnostics(
        generatedAtEpochMillis = dto.generatedAt,
        startedAtEpochMillis = dto.startedAt,
        memoryUsedMegabytes = dto.memoryUsedMegabytes,
        memoryMaxMegabytes = dto.memoryMaxMegabytes,
        database = dto.database.let {
            DatabaseDiagnostics(
                isReachable = it.reachable,
                responseMillis = it.responseMillis,
                schemaVersion = it.schemaVersion,
                activeConnections = it.activeConnections,
                idleConnections = it.idleConnections,
                waitingRequests = it.waitingRequests,
                maxConnections = it.maxConnections,
            )
        },
        integrations = dto.integrations.mapNotNull { integration ->
            val id = IntegrationId.parse(integration.provider) ?: return@mapNotNull null
            val status = IntegrationStatus.entries.firstOrNull { it.name == integration.status } ?: return@mapNotNull null
            IntegrationDiagnostics(id, status, integration.detail, integration.jobs)
        },
    )
}
