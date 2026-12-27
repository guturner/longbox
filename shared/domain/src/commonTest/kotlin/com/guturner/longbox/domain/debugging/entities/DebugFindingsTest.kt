package com.guturner.longbox.domain.debugging.entities

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.debugging.DebuggingFixtures.NOW
import com.guturner.longbox.domain.debugging.DebuggingFixtures.healthy
import com.guturner.longbox.domain.debugging.DebuggingFixtures.healthyServer
import com.guturner.longbox.domain.debugging.DebuggingFixtures.quietHour
import com.guturner.longbox.domain.debugging.constants.IntegrationStatus
import com.guturner.longbox.domain.logging.entities.AppLoggerEntry
import com.guturner.longbox.domain.logging.entities.LoggedApiCall
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.domain.monitoring.constants.ApiUsageSource
import com.guturner.longbox.domain.monitoring.entities.ApiLimit
import com.guturner.longbox.domain.monitoring.entities.ApiLimitStatus
import com.guturner.longbox.domain.monitoring.entities.ApiProviderUsage
import com.guturner.longbox.domain.monitoring.entities.ApiUsageCount
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DebugFindingsTest {
    private fun assertFinds(
        dump: DebugDump,
        vararg expected: String,
    ) {
        val findings = DebugFindings.of(dump)
        assertEquals(expected.size, findings.size, "$findings")
        expected.zip(findings).forEach { (part, finding) -> assertTrue(part in finding, "\"$part\" in \"$finding\"") }
    }

    private fun serverSays(change: ServerDiagnostics.() -> ServerDiagnostics) = healthy.copy(server = Result.Success(healthyServer.change()))

    private fun called(
        vararg statuses: Int?,
        path: String = "/api/v1/collection",
        durationMillis: Long = 10,
    ) = healthy.copy(
        entries = statuses.map {
            AppLoggerEntry(NOW, 'W', "API", "", apiCall = LoggedApiCall("id", "GET", "https://longbox.test$path", durationMillis, status = it))
        },
    )

    @Test
    fun testNothingWrongFindsNothing() = assertFinds(healthy)

    @Test
    fun testAServerThatCannotBeAskedIsTheFirstThingWrong() {
        assertFinds(healthy.copy(server = Result.Failure(ApplicationError.Offline)), "couldn't reach the server")
        assertFinds(healthy.copy(server = Result.Failure(ApplicationError.Unauthorized)), "sign in again")
        assertFinds(healthy.copy(server = Result.Failure(ApplicationError.NotFound)), "older than this app")
        assertFinds(healthy.copy(server = Result.Failure(ApplicationError.Unexpected("?"))), "couldn't say")
    }

    @Test
    fun testCredentialsAndKeysThatAreWrongOrMissing() {
        // Given
        val dump = serverSays {
            copy(
                integrations = listOf(
                    IntegrationDiagnostics(IntegrationId.METRON, IntegrationStatus.REJECTED, "HTTP 401", listOf("catalog")),
                    IntegrationDiagnostics(IntegrationId.COMICVINE, IntegrationStatus.NO_KEYS, null, emptyList()),
                ),
            )
        }

        // Then
        assertFinds(dump, "Metron rejected the server's credentials (HTTP 401)", "no keys")
    }

    @Test
    fun testADatabaseThatIsDownOrSwamped() {
        assertFinds(
            serverSays {
                copy(database = database.copy(isReachable = false, waitingRequests = 3))
            },
            "can't reach its database",
            "3 requests are waiting",
        )
        assertFinds(called(503, path = "/healthz"), "1 health checks said the server's database was down")
    }

    @Test
    fun testClocksThatDisagree() {
        assertFinds(serverSays { copy(generatedAtEpochMillis = NOW + 300_000) }, "300 seconds ahead")
        assertFinds(serverSays { copy(generatedAtEpochMillis = NOW - 120_000) }, "120 seconds behind")
        assertFinds(serverSays { copy(generatedAtEpochMillis = NOW + 5_000) })
    }

    @Test
    fun testRequestsThatWentWrongAreCountedByWhatWentWrong() {
        assertFinds(
            called(200, 401, 401, 429, 500, 502, null),
            "2 requests were refused",
            "1 requests were rate limited",
            "HTTP 500",
            "behind the server",
            "no answer",
        )
        assertFinds(called(403), "ALLOWED_GOOGLE_EMAILS")
        assertFinds(called(200, durationMillis = 6_000), "took 5 seconds or more")
    }

    @Test
    fun testOutsideApisNearTheirLimits() {
        // Given: Metron's minute blocked, ComicVine's hour past its warning for one resource
        val burst = ApiLimit("burst", 20, 60, warnAt = 16, blockAt = 18)
        val hourly = ApiLimit("hourly", 200, 3_600, warnAt = 150, blockAt = 180, perResource = true)
        val metron = ApiProviderUsage(
            IntegrationId.METRON,
            listOf("issue"),
            listOf(burst),
            listOf(ApiLimitStatus("burst", null, 18, 2, null, ApiUsageSource.REPORTED)),
            listOf(
                ApiUsageCount(0, "issue", ApiRequestOutcome.RATE_LIMITED, 2),
                ApiUsageCount(0, "issue", ApiRequestOutcome.FAILED, 3),
                ApiUsageCount(0, "issue", ApiRequestOutcome.HELD_BACK, 4),
            ),
            emptyList(),
        )
        val comicVine = ApiProviderUsage(
            IntegrationId.COMICVINE,
            listOf("issue"),
            listOf(hourly),
            listOf(
                ApiLimitStatus("hourly", "issue", 160, 40, null, ApiUsageSource.ESTIMATED),
                ApiLimitStatus("gone", null, 1, null, null, ApiUsageSource.ESTIMATED),
            ),
            emptyList(),
            emptyList(),
        )

        // Then
        assertFinds(
            healthy.copy(usage = Result.Success(quietHour.copy(providers = listOf(metron, comicVine)))),
            "Metron is at 18 of 20 per minute: Longbox is holding requests back",
            "2 of the server's requests to Metron were rate limited",
            "3 of the server's requests to Metron failed",
            "4 of the server's requests to Metron were held back",
            "for issue, past its warning",
        )
    }
}
