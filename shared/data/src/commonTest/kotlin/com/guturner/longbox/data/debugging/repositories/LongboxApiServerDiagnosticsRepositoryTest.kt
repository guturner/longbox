package com.guturner.longbox.data.debugging.repositories

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.debugging.entities.ServerDiagnostics
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class LongboxApiServerDiagnosticsRepositoryTest {
    private var isOld = false
    private val engine = MockEngine { request ->
        if (isOld || request.url.encodedPath != "$API_V1/diagnostics") {
            respond("", HttpStatusCode.NotFound)
        } else {
            respond(
                """{"generatedAt":2,"startedAt":1,"database":{"reachable":true,"schemaVersion":"9"},"integrations":[]}""",
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
    }
    private val repository = LongboxApiServerDiagnosticsRepository(LongboxApiClient(engine, "http://longbox.test", SessionTransport.CookieSession))

    @Test
    fun testTheServerSaysHowItIsDoing() = runTest {
        // When
        val diagnostics = assertIs<Result.Success<ServerDiagnostics>>(repository.findDiagnostics()).value

        // Then
        assertEquals("9", diagnostics.database.schemaVersion)
        assertEquals("http://longbox.test", repository.serverUrl)
    }

    @Test
    fun testAnOlderServerDoesNotHaveIt() = runTest {
        // Given
        isOld = true

        // Then
        assertEquals(ApplicationError.NotFound, assertIs<Result.Failure>(repository.findDiagnostics()).error)
    }
}
