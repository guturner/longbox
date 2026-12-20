package com.guturner.longbox.server.monitoring.persistence

import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.common.prepare
import com.guturner.longbox.server.common.queryList
import com.guturner.longbox.server.common.update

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

class JdbcApiUsageStore(private val db: Database) : ApiUsageStore {
    override suspend fun add(rows: List<ApiUsageRow>) {
        if (rows.isEmpty()) return
        db.transaction {
            rows.forEach { row ->
                prepare(
                    """
                    insert into api_usage (provider, resource, minute, outcome, requests) values (?, ?, ?, ?, ?)
                    on conflict (provider, resource, minute, outcome) do update set requests = api_usage.requests + excluded.requests
                    """.trimIndent(),
                    row.provider.value,
                    row.resource,
                    row.minute,
                    row.outcome.name,
                    row.requests,
                ).update()
            }
        }
    }

    override suspend fun since(minute: Long): List<ApiUsageRow> = db.transaction {
        prepare("select provider, resource, minute, outcome, requests from api_usage where minute >= ? order by minute", minute)
            .queryList { rs ->
                ApiUsageRow(
                    provider = IntegrationId(rs.getString("provider")),
                    resource = rs.getString("resource"),
                    minute = rs.getLong("minute"),
                    outcome = ApiRequestOutcome.valueOf(rs.getString("outcome")),
                    requests = rs.getInt("requests"),
                )
            }
    }

    override suspend fun pruneBefore(minute: Long) {
        db.transaction { prepare("delete from api_usage where minute < ?", minute).update() }
    }
}
