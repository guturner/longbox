package com.guturner.longbox.data.common.clients

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.data.common.entities.StoredTokens
import com.guturner.longbox.data.common.stores.TokenStore
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.client.request.get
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

    private val webCovers = webClient.newImageHttpClient()

    /** A cover, fetched the way the web image loader fetches it: through the server's image proxy. */
    private suspend fun cover(client: HttpClient = webCovers): HttpStatusCode = client.get("http://longbox.test$API_V1/image?src=cover.jpg").status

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
    fun testACoverThatHitsAnExpiredSessionRefreshesAndLoads() = runTest(dispatcher) {
        // When: the page opens with an expired access cookie and draws a cached cover
        val status = cover()

        // Then
        assertEquals(HttpStatusCode.OK, status)
        assertEquals(1, refreshes)
    }

    @Test
    fun testCoversAndApiCallsShareOneRefresh() = runTest(dispatcher) {
        // Given: covers and API calls all go out at once on an expired session
        refreshGate = CompletableDeferred()
        val covers = List(3) { async { cover() } }
        val collection = async { load("collection") }
        runCurrent()

        // When
        refreshGate!!.complete(Unit)

        // Then: one refresh, since a second with the spent cookie would sign the browser out
        assertEquals(listOf(HttpStatusCode.OK, HttpStatusCode.OK, HttpStatusCode.OK), covers.awaitAll())
        assertIs<Result.Success<HttpResponse>>(collection.await())
        assertEquals(1, refreshes)
    }

    @Test
    fun testACoverIsNotRetriedWhenTheSessionCannotBeRefreshed() = runTest(dispatcher) {
        // Given
        refreshWorks = false

        // When
        val status = cover()

        // Then
        assertEquals(HttpStatusCode.Unauthorized, status)
        assertEquals(1, refreshes)
    }

    @Test
    fun testACoverOnALiveSessionDoesNotRefresh() = runTest(dispatcher) {
        // Given
        signedIn = true

        // When
        val status = cover()

        // Then
        assertEquals(HttpStatusCode.OK, status)
        assertEquals(0, refreshes)
    }

    @Test
    fun testNativeCoversNeverRefreshTheSession() = runTest(dispatcher) {
        // Given: Android and desktop load covers straight from the catalog's CDN
        val nativeClient = LongboxApiClient(engine, "http://longbox.test", SessionTransport.Bearer(NoTokens))

        // When
        val status = cover(nativeClient.newImageHttpClient())

        // Then
        assertEquals(HttpStatusCode.Unauthorized, status)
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

    private object NoTokens : TokenStore {
        override suspend fun load(): StoredTokens? = null

        override suspend fun save(tokens: StoredTokens) = Unit

        override suspend fun clear() = Unit
    }
}
