package com.guturner.longbox.domain.debugging.usecases

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.debugging.DebuggingFixtures
import com.guturner.longbox.domain.debugging.DebuggingFixtures.NOW
import com.guturner.longbox.domain.debugging.entities.ClientEnvironment
import com.guturner.longbox.domain.debugging.entities.DebugDump
import com.guturner.longbox.domain.debugging.entities.DebugDumpArchive
import com.guturner.longbox.domain.debugging.entities.ServerDiagnostics
import com.guturner.longbox.domain.debugging.repositories.DebugDumpRepository
import com.guturner.longbox.domain.debugging.repositories.ServerDiagnosticsRepository
import com.guturner.longbox.domain.logging.entities.AppLoggerEntry
import com.guturner.longbox.domain.monitoring.constants.ApiUsageRange
import com.guturner.longbox.domain.monitoring.entities.ApiUsageReport
import com.guturner.longbox.domain.monitoring.repositories.ApiUsageRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CreateDebugDumpUseCaseTest {
    private val log = MutableStateFlow<List<AppLoggerEntry>>(emptyList())
    private var serverAnswer: Result<ServerDiagnostics> = Result.Success(DebuggingFixtures.healthyServer)
    private var packed: DebugDump? = null

    private val createDebugDump = CreateDebugDumpUseCase(
        log,
        object : ApiUsageRepository {
            override suspend fun findUsage(range: ApiUsageRange): Result<ApiUsageReport> =
                if (range == ApiUsageRange.HOUR) Result.Success(DebuggingFixtures.quietHour) else Result.Failure(ApplicationError.NotFound)
        },
        object : ServerDiagnosticsRepository {
            override val serverUrl = "https://longbox.test"
            override suspend fun findDiagnostics(): Result<ServerDiagnostics> {
                log.value += entry("asked the server", NOW)
                return serverAnswer
            }
        },
        object : DebugDumpRepository {
            override suspend fun pack(dump: DebugDump): DebugDumpArchive {
                packed = dump
                return DebugDumpArchive("dump.zip", byteArrayOf(1))
            }
        },
        nowMillis = { NOW },
    )

    private fun entry(
        message: String,
        at: Long,
    ) = AppLoggerEntry(at, 'I', "TEST", message)

    @Test
    fun testItSavesTheLastHourOfTheLogWithWhatTheServerSays() = runTest {
        // Given
        log.value = listOf(entry("too old", NOW - 3_600_001), entry("an hour ago", NOW - 3_600_000), entry("recent", NOW - 1))

        // When
        val archive = createDebugDump(ClientEnvironment("Web"))

        // Then: gathering the dump is in it too
        val dump = packed!!
        assertEquals("dump.zip", archive.fileName)
        assertEquals(listOf("an hour ago", "recent", "asked the server"), dump.entries.map { it.message })
        assertFalse(dump.startsLate)
        assertEquals(Result.Success(DebuggingFixtures.quietHour), dump.usage)
        assertEquals("https://longbox.test", dump.serverUrl)
        assertEquals("Web", dump.environment.platform)
    }

    @Test
    fun testAServerThatCannotBeReachedIsPartOfTheDumpNotTheEndOfIt() = runTest {
        // Given
        serverAnswer = Result.Failure(ApplicationError.Offline)

        // When
        createDebugDump(ClientEnvironment())

        // Then: and an app that just started says its log is short
        assertEquals(serverAnswer, packed!!.server)
        assertTrue(packed!!.startsLate)
    }
}
