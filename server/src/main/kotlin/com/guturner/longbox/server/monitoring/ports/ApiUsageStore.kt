package com.guturner.longbox.server.monitoring.ports

import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome

/** [requests] to [provider]'s [resource] in epoch [minute] that ended as [outcome] (FEAT-40). */
data class ApiUsageRow(
    val provider: IntegrationId,
    val resource: String,
    val minute: Long,
    val outcome: ApiRequestOutcome,
    val requests: Int,
)

/** The server's outside API usage, a minute at a time (FEAT-40). */
interface ApiUsageStore {
    /** Adds [rows] to what's counted for their minutes. */
    suspend fun add(rows: List<ApiUsageRow>)

    /** Everything from epoch minute [minute] on. */
    suspend fun since(minute: Long): List<ApiUsageRow>

    /** Forgets minutes before [minute]. */
    suspend fun pruneBefore(minute: Long)
}
