package com.guturner.longbox.data.debugging.repositories

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.debugging.constants.IntegrationStatus
import com.guturner.longbox.domain.debugging.entities.ClientEnvironment
import com.guturner.longbox.domain.debugging.entities.DatabaseDiagnostics
import com.guturner.longbox.domain.debugging.entities.DebugDump
import com.guturner.longbox.domain.debugging.entities.DebugDumpArchive
import com.guturner.longbox.domain.debugging.entities.IntegrationDiagnostics
import com.guturner.longbox.domain.debugging.entities.ServerDiagnostics
import com.guturner.longbox.domain.logging.entities.AppLoggerEntry
import com.guturner.longbox.domain.logging.entities.LoggedApiCall
import com.guturner.longbox.domain.logging.entities.LoggedBody
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.domain.monitoring.constants.ApiUsageRange
import com.guturner.longbox.domain.monitoring.constants.ApiUsageSource
import com.guturner.longbox.domain.monitoring.entities.ApiLimit
import com.guturner.longbox.domain.monitoring.entities.ApiLimitStatus
import com.guturner.longbox.domain.monitoring.entities.ApiProviderUsage
import com.guturner.longbox.domain.monitoring.entities.ApiUsageCount
import com.guturner.longbox.domain.monitoring.entities.ApiUsageReport
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.util.zip.ZipFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What's in a debug dump (#155), opened with Java's own zip reader, which checks each file's length and checksum. */
class ZipDebugDumpRepositoryTest {
    private val now = 1_798_391_731_250L // 2026-12-27T17:15:31.250Z

    private val failed = AppLoggerEntry(
        now - 1_000,
        'W',
        "API",
        "GET /api/v1/releases → 429 in 41 ms: Catalog is busy\nforged line",
        mapOf("status" to "429", "hint" to "Too many requests"),
        LoggedApiCall(
            "id-1",
            "GET",
            "https://longbox.test/api/v1/releases?week=1",
            41,
            status = 429,
            responseHeaders = mapOf("Retry-After" to "30"),
            responseBody = LoggedBody("""{"code":"rate_limited"}"""),
        ),
        id = 7,
    )

    private val dump = DebugDump(
        createdAtEpochMillis = now,
        environment = ClientEnvironment("Android", "1.2.3", "Android 16, Pixel"),
        serverUrl = "https://longbox.test",
        entries = listOf(AppLoggerEntry(now - 2_000, 'I', "Scan", "Queued scan – “Bátman”"), failed),
        startsLate = true,
        usage = Result.Success(
            ApiUsageReport(
                ApiUsageRange.HOUR,
                listOf(now - 60_000),
                listOf(
                    ApiProviderUsage(
                        IntegrationId.METRON,
                        listOf("issue"),
                        listOf(ApiLimit("burst", 20, 60, warnAt = 16, blockAt = 18)),
                        listOf(ApiLimitStatus("burst", null, 18, 2, null, ApiUsageSource.REPORTED)),
                        listOf(ApiUsageCount(0, "issue", ApiRequestOutcome.SUCCEEDED, 18)),
                        emptyList(),
                    ),
                ),
                now,
            ),
        ),
        server = Result.Success(
            ServerDiagnostics(
                now,
                now - 60_000,
                100,
                512,
                DatabaseDiagnostics(true, 2, "9", 1, 4, 0, 5),
                listOf(IntegrationDiagnostics(IntegrationId.EBAY, IntegrationStatus.REJECTED, "HTTP 401", listOf("marketplace"))),
            ),
        ),
    )

    private fun DebugDumpArchive.files(): Map<String, String> {
        val file = File.createTempFile("dump", ".zip").apply {
            deleteOnExit()
            writeBytes(bytes)
        }
        return ZipFile(file).use { zip -> zip.entries().asSequence().associate { it.name to zip.getInputStream(it).readBytes().decodeToString() } }
    }

    @Test
    fun testTheZipOpensAnywhereAndSaysWhenItWasMade() = runTest {
        // When
        val archive = ZipDebugDumpRepository().pack(dump)

        // Then
        assertEquals("longbox-debug-2026-12-27T17-15-31Z.zip", archive.fileName)
        assertEquals(listOf("summary.md", "app-logs.txt", "app-logs.jsonl", "api-monitor.json", "server-diagnostics.json"), archive.files().keys.toList())
    }

    @Test
    fun testTheLogIsALineAnEntryForPeopleAndForTools() = runTest {
        // When
        val files = ZipDebugDumpRepository().pack(dump).files()
        val text = files.getValue("app-logs.txt").trim().lines()
        val json = files.getValue("app-logs.jsonl").trim().lines().map { Json.parseToJsonElement(it).jsonObject }

        // Then: a line break in a message can't pass for another entry
        assertEquals(2, text.size)
        assertTrue(text[0].endsWith("INFO  [Scan] Queued scan – “Bátman”"), text[0])
        assertTrue(text[1].endsWith("busy forged line status=429 hint=\"Too many requests\""), text[1])
        val call = json[1].getValue("apiCall").jsonObject
        assertTrue(call.getValue("curl").jsonPrimitive.content.startsWith("curl -i"))
        val response = call.getValue("response").jsonObject
        assertEquals("""{"code":"rate_limited"}""", response.getValue("body").jsonPrimitive.content)
        assertEquals("30", response.getValue("headers").jsonObject.getValue("Retry-After").jsonPrimitive.content)
    }

    @Test
    fun testTheSummaryLeadsWithWhatLooksWrong() = runTest {
        // When
        val files = ZipDebugDumpRepository().pack(dump).files()
        val summary = files.getValue("summary.md")

        // Then
        listOf(
            "Android 1.2.3",
            "doesn't reach back the whole hour",
            "eBay rejected the server's credentials (HTTP 401)",
            "Metron is at 18 of 20 per minute: Longbox is holding requests back.",
            "connected, answered in 2 ms, schema version 9",
            "| Metron | 18 | 0 | 0 | 0 | burst 18 of 20 (BLOCK) |",
            "0 ERROR, 1 WARN, 1 INFO, 0 DEBUG",
            "| GET /api/v1/releases | 429 | 1 | 41 ms |",
        ).forEach { assertTrue(it in summary, "\"$it\" in:\n$summary") }
        val provider = Json.parseToJsonElement(files.getValue("api-monitor.json")).jsonObject.getValue("providers").jsonArray.single()
        assertEquals("metron", provider.jsonObject.getValue("provider").jsonPrimitive.content)
    }

    @Test
    fun testWhatCouldNotBeFetchedSaysSo() = runTest {
        // Given
        val away = dump.copy(
            entries = emptyList(),
            environment = ClientEnvironment(),
            usage = Result.Failure(ApplicationError.Unexpected("Odd")),
            server = Result.Failure(ApplicationError.Offline),
        )

        // When
        val files = ZipDebugDumpRepository().pack(away).files()

        // Then
        assertTrue("The server couldn't be reached" in files.getValue("server-diagnostics.json"))
        assertTrue("Odd" in files.getValue("api-monitor.json"))
        assertEquals("", files.getValue("app-logs.txt"))
        assertFalse("| Request |" in files.getValue("summary.md"))
    }
}
