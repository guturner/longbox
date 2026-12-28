package com.guturner.longbox.server.debugging.rest

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.debugging.dtos.ServerDiagnosticsResponse
import com.guturner.longbox.server.longboxServer
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ServerDiagnosticsRoutesTest {

    @Test
    fun testDiagnosticsNeedSignIn() = longboxServer {
        // Then
        assertEquals(HttpStatusCode.Unauthorized, jsonClient().get("$API_V1/diagnostics").status)
    }

    @Test
    fun testTheServerSaysHowItIsDoing() = longboxServer {
        // Given: Metron has refused its keys, and the server has been up a minute
        val started = Instant.parse("2027-01-01T12:00:00Z")
        outside.now = started
        metron.failWith = HttpStatusCode.Unauthorized
        val client = signedIn()
        client.get("$API_V1/comics/42")
        outside.now = started.plusSeconds(60)

        // When
        val answer = client.get("$API_V1/diagnostics").body<ServerDiagnosticsResponse>()

        // Then
        assertEquals(started.toEpochMilli() to started.plusSeconds(60).toEpochMilli(), answer.startedAt to answer.generatedAt)
        assertTrue(answer.memoryUsedMegabytes in 1..answer.memoryMaxMegabytes)
        assertTrue(answer.database.reachable)
        assertNotNull(answer.database.schemaVersion)
        assertEquals(mapOf("metron" to "REJECTED", "comicvine" to "NO_KEYS", "ebay" to "NO_KEYS"), answer.integrations.associate { it.provider to it.status })
    }
}
