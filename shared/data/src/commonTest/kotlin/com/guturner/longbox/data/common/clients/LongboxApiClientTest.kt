package com.guturner.longbox.data.common.clients

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpStatusCode
import io.ktor.http.takeFrom
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class LongboxApiClientTest {

    /** The browser's session: false once the access cookie has expired. */
    private var signedIn = false

    /** Whether the refresh cookie still works. */
    private var refreshWorks = true

    /** When set, the server waits for it before answering a refresh. */
    private var refreshGate: CompletableDeferred<Unit>? = null

    private var refreshes = 0

    /** The fake server answers on the test's scheduler, so running the test's work runs the server's too. */
    private val dispatcher = StandardTestDispatcher(TestCoroutineScheduler())

    private val engine = MockEngine(
        MockEngineConfig().apply {
            dispatcher = this@LongboxApiClientTest.dispatcher
            addHandler { request -> server(request) }
        },
    )

    private val webClient = LongboxApiClient(engine, "http://longbox.test", SessionTransport.CookieSession)

    private suspend fun MockRequestHandleScope.server(request: HttpRequestData): HttpResponseData = when (request.url.encodedPath) {
        "$API_V1/auth/refresh" -> {
            refreshes++
            refreshGate?.await()
            signedIn = refreshWorks
            respond("", if (refreshWorks) HttpStatusCode.NoContent else HttpStatusCode.Unauthorized)
        }

        else -> respond("", if (signedIn) HttpStatusCode.OK else HttpStatusCode.Unauthorized)
    }

    private suspend fun load(path: String): Result<HttpResponse> = webClient.send { url.takeFrom("$API_V1/$path") }

    @Test
    fun testRequestsThatHitAnExpiredSessionTogetherShareOneRefresh() = runTest(dispatcher) {
        // Given: a screen opens and loads several things at once
        refreshGate = CompletableDeferred()
        val loads = listOf("collection", "pull-list", "auth/me").map { async { load(it) } }
        runCurrent()

        // When
        refreshGate!!.complete(Unit)

        // Then: one refresh, since a second with the spent cookie would sign the browser out
        loads.awaitAll().forEach { assertIs<Result.Success<HttpResponse>>(it) }
        assertEquals(1, refreshes)
    }

    @Test
    fun testTheSessionIsRefreshedAgainWhenItExpiresAgain() = runTest(dispatcher) {
        // Given
        load("collection")

        // When: fifteen minutes later
        signedIn = false
        val result = load("collection")

        // Then
        assertIs<Result.Success<HttpResponse>>(result)
        assertEquals(2, refreshes)
    }

    @Test
    fun testARequestThatDoesNotNeedARefreshDoesNotRefresh() = runTest(dispatcher) {
        // Given
        signedIn = true

        // When
        val result = load("collection")

        // Then
        assertIs<Result.Success<HttpResponse>>(result)
        assertEquals(0, refreshes)
    }

    @Test
    fun testAFailedRefreshIsSharedAndEndsTheSession() = runTest(dispatcher) {
        // Given: the refresh cookie no longer works
        refreshWorks = false
        var expiries = 0
        webClient.onSessionExpired = { expiries++ }
        refreshGate = CompletableDeferred()
        val loads = listOf("collection", "pull-list").map { async { load(it) } }
        runCurrent()

        // When
        refreshGate!!.complete(Unit)

        // Then: tried once, and every request reports it
        loads.awaitAll().forEach { assertEquals(ApplicationError.Unauthorized, assertIs<Result.Failure>(it).error) }
        assertEquals(1, refreshes)
        assertTrue(expiries > 0)
    }
}
