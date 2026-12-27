package com.guturner.longbox.data.debugging.mappers

import com.guturner.longbox.contract.debugging.dtos.ServerDiagnosticsResponse
import com.guturner.longbox.contract.debugging.mappers.ServerDiagnosticsMapper
import com.guturner.longbox.contract.monitoring.dtos.ApiUsageResponse
import com.guturner.longbox.contract.monitoring.mappers.ApiUsageMapper
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.debugging.entities.DebugDump
import com.guturner.longbox.domain.debugging.entities.DebugFindings
import com.guturner.longbox.domain.logging.entities.AppLoggerEntry
import com.guturner.longbox.domain.logging.entities.LoggedApiCall
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.time.Instant

/**
 * A debug dump as files (#155): a summary to read first, the log for people (.txt) and for tools (.jsonl, one JSON
 * object a line), and the server's answers as JSON. Times are UTC, as in the server's log.
 */
internal object DebugDumpMapper {
    const val SUMMARY = "summary.md"
    const val LOG_TEXT = "app-logs.txt"
    const val LOG_JSON = "app-logs.jsonl"
    const val API_MONITOR = "api-monitor.json"
    const val SERVER = "server-diagnostics.json"

    private val pretty = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    /** "longbox-debug-2026-12-27T17-20-31Z.zip": no colons, which Windows doesn't allow in names. */
    fun asFileName(dump: DebugDump): String = "longbox-debug-${utc(dump.createdAtEpochMillis / 1_000 * 1_000).replace(':', '-')}.zip"

    fun asFiles(dump: DebugDump): Map<String, String> = linkedMapOf(
        SUMMARY to summary(dump),
        LOG_TEXT to dump.entries.joinToString("") { asText(it) + "\n" },
        LOG_JSON to dump.entries.joinToString("") { asJson(it).toString() + "\n" },
        API_MONITOR to when (val usage = dump.usage) {
            is Result.Success -> pretty.encodeToString(ApiUsageResponse.serializer(), ApiUsageMapper.asApiUsageResponse(usage.value))
            is Result.Failure -> notFetched(usage.error)
        },
        SERVER to when (val server = dump.server) {
            is Result.Success -> pretty.encodeToString(
                ServerDiagnosticsResponse.serializer(),
                ServerDiagnosticsMapper.asServerDiagnosticsResponse(server.value),
            )

            is Result.Failure -> notFetched(server.error)
        },
    )

    private fun notFetched(error: ApplicationError): String =
        pretty.encodeToString(JsonObject.serializer(), buildJsonObject { put("notFetched", describe(error)) })

    private fun describe(error: ApplicationError): String = when (error) {
        ApplicationError.Offline -> "The server couldn't be reached"
        ApplicationError.Unauthorized -> "Not signed in"
        ApplicationError.NotFound -> "The server doesn't have this; it may be older than the app"
        is ApplicationError.RateLimited -> "Rate limited"
        is ApplicationError.InvalidInput -> error.message
        is ApplicationError.Unexpected -> error.message
        is ApplicationError.InvalidBarcode -> error.reason.message
    }

    private fun asText(entry: AppLoggerEntry): String {
        val fields = entry.fields.entries.joinToString("") { (name, value) -> " $name=${if (value.any { it.isWhitespace() }) "\"$value\"" else value}" }
        // One entry, one line, whatever's in it.
        return "${utc(entry.addedAtEpochMillis)} ${entry.levelName.padEnd(5)} [${entry.tag}] ${entry.message}$fields".replace(Regex("[\\r\\n]+"), " ")
    }

    private fun asJson(entry: AppLoggerEntry): JsonObject = buildJsonObject {
        put("timestamp", utc(entry.addedAtEpochMillis))
        put("level", entry.levelName)
        put("tag", entry.tag)
        put("message", entry.message)
        if (entry.fields.isNotEmpty()) putJsonObject("fields") { entry.fields.forEach { (name, value) -> put(name, value) } }
        entry.apiCall?.let { call -> putJsonObject("apiCall") { putCall(call) } }
    }

    private fun JsonObjectBuilder.putCall(call: LoggedApiCall) {
        put("curl", call.toCurl())
        putJsonObject("request") {
            put("method", call.method)
            put("url", call.url)
            putJsonObject("headers") { call.requestHeaders.forEach { (name, value) -> put(name, value) } }
            call.requestBody?.let {
                put("body", it.text)
                put("bodyTruncated", it.isTruncated)
            }
        }
        call.status?.let { status ->
            putJsonObject("response") {
                put("status", status)
                putJsonObject("headers") { call.responseHeaders.forEach { (name, value) -> put(name, value) } }
                call.responseBody?.let {
                    put("body", it.text)
                    put("bodyTruncated", it.isTruncated)
                }
            }
        }
    }

    private fun summary(dump: DebugDump): String = buildString {
        appendLine("# Longbox debug dump")
        appendLine()
        appendLine("| | |")
        appendLine("|---|---|")
        appendLine("| Created | ${utc(dump.createdAtEpochMillis)} |")
        appendLine("| Covers | ${utc(dump.windowStartEpochMillis)} onwards (${DebugDump.WINDOW_MINUTES} minutes) |")
        appendLine("| App | ${listOfNotNull(dump.environment.platform, dump.environment.appVersion).joinToString(" ")} |")
        dump.environment.system?.let { appendLine("| Runs on | $it |") }
        appendLine("| Server | ${dump.serverUrl} |")
        if (dump.startsLate) {
            val first = dump.entries.firstOrNull()?.let { " Its first entry is from ${utc(it.addedAtEpochMillis)}." }.orEmpty()
            appendLine()
            appendLine("The log doesn't reach back the whole hour: the app started, or its log filled up, since.$first")
        }

        section("What looks wrong")
        DebugFindings.of(dump).ifEmpty { listOf("Nothing stands out.") }.forEach { appendLine("- $it") }

        section("Server")
        when (val server = dump.server) {
            is Result.Failure -> appendLine("${describe(server.error)}.")

            is Result.Success -> server.value.let { diagnostics ->
                val database = diagnostics.database
                val answer = if (database.isReachable) "connected, answered in ${database.responseMillis} ms" else "not reachable"
                appendLine(
                    "- Up since ${utc(diagnostics.startedAtEpochMillis)}, using ${diagnostics.memoryUsedMegabytes} of ${diagnostics.memoryMaxMegabytes} MB",
                )
                appendLine("- Database: $answer, schema version ${database.schemaVersion ?: "unknown"}")
                appendLine(
                    "- Database connections: ${database.activeConnections} busy, ${database.idleConnections} idle, " +
                        "of ${database.maxConnections} at most; ${database.waitingRequests} requests waiting",
                )
                diagnostics.integrations.forEach { integration ->
                    val detail = integration.detail?.let { " ($it)" }.orEmpty()
                    val jobs = integration.jobs.joinToString().ifEmpty { "nothing" }
                    appendLine("- ${integration.id.displayName}: ${integration.status.label}$detail; used for $jobs")
                }
            }
        }

        section("Outside APIs, last hour")
        when (val usage = dump.usage) {
            is Result.Failure -> appendLine("${describe(usage.error)}.")

            is Result.Success -> {
                appendLine("| Provider | " + ApiRequestOutcome.entries.joinToString(" | ") { it.label } + " | Limits now |")
                appendLine("|---|" + "---|".repeat(ApiRequestOutcome.entries.size + 1))
                usage.value.providers.forEach { provider ->
                    val counts = ApiRequestOutcome.entries.joinToString(" | ") { outcome ->
                        provider.requests.filter { it.outcome == outcome }.sumOf { it.count }.toString()
                    }
                    val limits = provider.statuses.joinToString("; ") { status ->
                        val scope = listOfNotNull(status.limitKey, status.resource).joinToString(" ")
                        "$scope ${status.used} of ${provider.limit(status.limitKey)?.requests ?: "?"} (${provider.levelOf(status)})"
                    }
                    appendLine("| ${provider.provider.displayName} | $counts | $limits |")
                }
            }
        }

        section("App log")
        appendLine(listOf("ERROR", "WARN", "INFO", "DEBUG").joinToString(", ") { level -> "${dump.entries.count { it.levelName == level }} $level" })
        val calls = dump.entries.mapNotNull { it.apiCall }
        if (calls.isNotEmpty()) {
            appendLine()
            appendLine("| Request | Status | Times | Slowest |")
            appendLine("|---|---|---|---|")
            calls.groupBy { "${it.method} ${it.url.removePrefix(dump.serverUrl).substringBefore('?')}" to it.status }
                .entries.sortedByDescending { it.value.size }
                .forEach { (key, same) ->
                    appendLine("| ${key.first} | ${key.second ?: "no answer"} | ${same.size} | ${same.maxOf { it.durationMillis }} ms |")
                }
        }

        section("Files")
        appendLine("- `$LOG_TEXT`: the log, a line an entry")
        appendLine("- `$LOG_JSON`: the same with each request's curl command, headers and bodies, a JSON object an entry (`jq` reads it)")
        appendLine("- `$API_MONITOR`: the server's requests to outside APIs, a bar a minute, and their limits")
        appendLine("- `$SERVER`: how the server and its database are doing, and which integrations have working keys")
        appendLine()
        appendLine("Match a `requestId` with the server's own log (`docker logs`), which has it in square brackets.")
        appendLine("Tokens, cookies and email addresses are left out. Comics and box names are not.")
    }

    private fun StringBuilder.section(title: String) {
        appendLine()
        appendLine("## $title")
        appendLine()
    }

    private fun utc(epochMillis: Long): String = Instant.fromEpochMilliseconds(epochMillis).toString()
}
