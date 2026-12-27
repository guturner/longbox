package com.guturner.longbox.contract.debugging.dtos

import kotlinx.serialization.Serializable

/**
 * `GET /api/v1/diagnostics` (#155): how the server is doing, for the apps' debug dumps, which get passed around. Add a
 * field only if it's safe to post in public: never an address, a name, an email, a key, or a setting's value.
 */
@Serializable
data class ServerDiagnosticsResponse(
    val generatedAt: Long,
    val startedAt: Long,
    val memoryUsedMegabytes: Long = 0,
    val memoryMaxMegabytes: Long = 0,
    val database: DatabaseDiagnosticsDto,
    val integrations: List<IntegrationDiagnosticsDto> = emptyList(),
)

@Serializable
data class DatabaseDiagnosticsDto(
    val reachable: Boolean,
    val responseMillis: Long? = null,
    val schemaVersion: String? = null,
    val activeConnections: Int = 0,
    val idleConnections: Int = 0,
    val waitingRequests: Int = 0,
    val maxConnections: Int = 0,
)

/** [status] is READY, OFF, NO_KEYS or REJECTED. */
@Serializable
data class IntegrationDiagnosticsDto(
    val provider: String,
    val status: String,
    val detail: String? = null,
    val jobs: List<String> = emptyList(),
)
