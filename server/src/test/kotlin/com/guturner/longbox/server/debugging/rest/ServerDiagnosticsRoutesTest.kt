package com.guturner.longbox.server.debugging.rest

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.debugging.dtos.ServerDiagnosticsResponse
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.debugging.constants.IntegrationStatus
import com.guturner.longbox.domain.debugging.entities.DatabaseDiagnostics
import com.guturner.longbox.domain.debugging.entities.IntegrationDiagnostics
import com.guturner.longbox.server.TestSessions
import com.guturner.longbox.server.debugging.services.ServerDiagnosticsService
import com.guturner.longbox.server.jsonClient
import com.guturner.longbox.server.longboxApi
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ServerDiagnosticsRoutesTest {
    private val sessions = TestSessions()
    private var now = 1_000L
    private val diagnostics = ServerDiagnosticsService(
        database = { DatabaseDiagnostics(true, 2, "9", 1, 4, 0, 5) },
        integrations = { listOf(IntegrationDiagnostics(IntegrationId.METRON, IntegrationStatus.REJECTED, "HTTP 401", listOf("catalog"))) },
        nowMillis = { now },
    )

    @Test
    fun testDiagnosticsNeedSignIn() = testApplication {
        // Given
        longboxApi(sessions.tokens) { serverDiagnosticsRoutes(diagnostics) }

        // Then
        assertEquals(HttpStatusCode.Unauthorized, jsonClient().get("$API_V1/diagnostics").status)
    }

    @Test
    fun testTheServerSaysHowItIsDoing() = testApplication {
        // Given
        longboxApi(sessions.tokens) { serverDiagnosticsRoutes(diagnostics) }
        now = 61_000

        // When
        val answer = jsonClient(sessions.signIn().tokens.accessToken).get("$API_V1/diagnostics").body<ServerDiagnosticsResponse>()

        // Then
        assertEquals(1_000 to 61_000L, answer.startedAt.toInt() to answer.generatedAt)
        assertTrue(answer.memoryUsedMegabytes in 1..answer.memoryMaxMegabytes)
        assertEquals("9", answer.database.schemaVersion)
        assertEquals("REJECTED", answer.integrations.single().status)
    }
}
