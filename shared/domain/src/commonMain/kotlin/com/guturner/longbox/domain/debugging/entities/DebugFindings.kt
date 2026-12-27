package com.guturner.longbox.domain.debugging.entities

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.debugging.constants.IntegrationStatus
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.domain.monitoring.constants.ApiUsageLevel
import com.guturner.longbox.domain.monitoring.entities.ApiProviderUsage
import kotlin.math.abs

/**
 * What looks wrong in a debug dump, worst first, at the top of its summary (#155): rejected credentials, rate limits,
 * a server or database that doesn't answer, and settings that are missing. Only what the dump shows, never a guess.
 */
object DebugFindings {
    private const val MAX_CLOCK_SKEW_MILLIS = 60_000L
    private const val SLOW_MILLIS = 5_000L
    private const val HEALTH_CHECK = "/healthz"

    fun of(dump: DebugDump): List<String> = serverFindings(dump) + callFindings(dump) + usageFindings(dump)

    private fun serverFindings(dump: DebugDump): List<String> = when (val server = dump.server) {
        is Result.Failure -> listOf(
            when (server.error) {
                ApplicationError.Offline -> "The app couldn't reach the server, or something in front of it answered instead."
                ApplicationError.Unauthorized -> "The server didn't accept this app's session: sign in again."
                ApplicationError.NotFound -> "The server doesn't offer diagnostics: it's older than this app."
                else -> "The server couldn't say how it's doing."
            },
        )

        is Result.Success -> buildList {
            val diagnostics = server.value
            if (!diagnostics.database.isReachable) add("The server is up, but can't reach its database.")
            if (diagnostics.database.waitingRequests > 0) add("${diagnostics.database.waitingRequests} requests are waiting for a database connection.")
            diagnostics.integrations.forEach { integration ->
                val name = integration.id.displayName
                when (integration.status) {
                    IntegrationStatus.REJECTED ->
                        add("$name rejected the server's credentials (${integration.detail ?: "no reason given"}). Fix them, then restart the server.")

                    IntegrationStatus.NO_KEYS -> add("$name is switched on, but the server has no keys for it.")

                    IntegrationStatus.OFF, IntegrationStatus.READY -> Unit
                }
            }
            val skew = diagnostics.generatedAtEpochMillis - dump.createdAtEpochMillis
            if (abs(skew) > MAX_CLOCK_SKEW_MILLIS) {
                add("The server's clock is ${abs(skew) / 1_000} seconds ${if (skew > 0) "ahead of" else "behind"} this device's, which can break sign-in.")
            }
        }
    }

    private fun callFindings(dump: DebugDump): List<String> {
        val calls = dump.entries.mapNotNull { it.apiCall }
        val noAnswer = calls.count { it.status == null }
        val databaseDown = calls.count { it.url.endsWith(HEALTH_CHECK) && it.status == 503 }
        val slow = calls.count { it.durationMillis >= SLOW_MILLIS }

        fun answered(vararg statuses: Int) = calls.count { call -> statuses.any { it == call.status } }
        return listOf(
            databaseDown to "health checks said the server's database was down",
            answered(401) to "requests were refused (HTTP 401): the session had ended, or a catalog rejected the server's credentials; their hints say which",
            answered(403) to "requests were forbidden (HTTP 403): is the account in ALLOWED_GOOGLE_EMAILS?",
            answered(429) to "requests were rate limited (HTTP 429)",
            answered(500) to "requests hit an error in the server (HTTP 500); its log has the cause, under the request id",
            answered(502, 504) to "requests failed behind the server (HTTP 502 or 504): a catalog, a marketplace or a proxy",
            noAnswer to "requests got no answer at all",
            slow to "requests took ${SLOW_MILLIS / 1_000} seconds or more",
        ).mapNotNull { (count, what) -> "$count $what.".takeIf { count > 0 } }
    }

    private fun usageFindings(dump: DebugDump): List<String> {
        val report = (dump.usage as? Result.Success)?.value ?: return emptyList()
        return report.providers.flatMap { usage -> limitFindings(usage) + outcomeFindings(usage) }
    }

    private fun limitFindings(usage: ApiProviderUsage): List<String> = usage.statuses.mapNotNull { status ->
        val limit = usage.limit(status.limitKey) ?: return@mapNotNull null
        val scope = status.resource?.let { " for $it" }.orEmpty()
        val spent = "${usage.provider.displayName} is at ${status.used} of ${limit.description}$scope"
        when (usage.levelOf(status)) {
            ApiUsageLevel.BLOCK -> "$spent: Longbox is holding requests back."
            ApiUsageLevel.WARN -> "$spent, past its warning."
            ApiUsageLevel.OK -> null
        }
    }

    private fun outcomeFindings(usage: ApiProviderUsage): List<String> {
        val name = usage.provider.displayName

        fun ended(outcome: ApiRequestOutcome) = usage.requests.filter { it.outcome == outcome }.sumOf { it.count }
        return listOf(
            ended(ApiRequestOutcome.RATE_LIMITED) to "of the server's requests to $name were rate limited",
            ended(ApiRequestOutcome.FAILED) to "of the server's requests to $name failed",
            ended(ApiRequestOutcome.HELD_BACK) to "of the server's requests to $name were held back at Longbox's own limit",
        ).mapNotNull { (count, what) -> "$count $what.".takeIf { count > 0 } }
    }
}
