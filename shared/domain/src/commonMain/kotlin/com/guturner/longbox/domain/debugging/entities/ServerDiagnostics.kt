package com.guturner.longbox.domain.debugging.entities

import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.debugging.constants.IntegrationStatus

/**
 * How the server is doing, for a debug dump (#155). Every field is named here on purpose: counts, times and states, and
 * nothing that says where the database is, who anyone is, or what a key or setting holds.
 */
data class ServerDiagnostics(
    /** By the server's clock, which sign-in tokens go by. */
    val generatedAtEpochMillis: Long,
    val startedAtEpochMillis: Long,
    val memoryUsedMegabytes: Long,
    val memoryMaxMegabytes: Long,
    val database: DatabaseDiagnostics,
    val integrations: List<IntegrationDiagnostics>,
)

data class DatabaseDiagnostics(
    val isReachable: Boolean,
    /** How long a trivial query took, waiting for a connection included; null when it failed. */
    val responseMillis: Long?,
    /** The last migration run, such as "9". */
    val schemaVersion: String?,
    val activeConnections: Int,
    val idleConnections: Int,
    /** Requests waiting for a connection: more than 0 for long means the pool is too small or a query is stuck. */
    val waitingRequests: Int,
    val maxConnections: Int,
)

data class IntegrationDiagnostics(
    val id: IntegrationId,
    val status: IntegrationStatus,
    /** Why it's [IntegrationStatus.REJECTED], in Longbox's words, such as "HTTP 401". */
    val detail: String?,
    /** The jobs it's doing, as `integrations.yml` names them. */
    val jobs: List<String>,
)
