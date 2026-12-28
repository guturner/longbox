package com.guturner.longbox.server.collecting.clients.comicvine

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.server.DroppedConnections
import com.guturner.longbox.server.collecting.clients.comicvine.dtos.ComicVineIssue
import com.guturner.longbox.server.common.ComicVineConfig
import com.guturner.longbox.server.common.CredentialGuard
import com.guturner.longbox.server.common.RateLimiter
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.server.application.ApplicationCall
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.netty.NettyApplicationEngine
import io.ktor.server.request.header
import io.ktor.server.request.uri
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.coroutines.runBlocking
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The ComicVine client with its real OkHttp engine, over real sockets. [ComicVineClientTest] swaps the engine for a
 * fake, so what OkHttp itself does is checked here: above all that the key, which has to go in the URL, is never sent
 * twice for one request or anywhere else.
 */
class ComicVineClientOverTheWireTest {
    private val seen = CopyOnWriteArrayList<String>()
    private val guard = CredentialGuard("ComicVine")
    private var server: EmbeddedServer<NettyApplicationEngine, NettyApplicationEngine.Configuration>? = null

    @AfterTest
    fun tearDown() {
        server?.stop(0, 0)
    }

    /** Starts a stand-in ComicVine and returns its API root. */
    private fun comicVine(answer: suspend ApplicationCall.() -> Unit): String {
        val started = embeddedServer(Netty, port = 0, host = "127.0.0.1") {
            routing {
                get("{...}") {
                    seen += call.request.uri
                    call.answer()
                }
            }
        }.start()
        server = started
        return "http://127.0.0.1:${runBlocking { started.engine.resolvedConnectors().single().port }}/api/"
    }

    private fun client(baseUrl: String) = ComicVineClient(
        ComicVineConfig(apiKey = "s3cret-key", userAgent = "Longbox/1.0 (test)"),
        ComicVineLimits(),
        guard = guard,
        pace = RateLimiter(listOf(RateLimiter.Window(1_000, 100, waits = true))),
        baseUrl = baseUrl,
    )

    @Test
    fun testARealRoundTripNamesTheClientAndReadsTheIssue() = runBlocking {
        // Given
        var userAgent: String? = null
        val base = comicVine {
            userAgent = request.header(HttpHeaders.UserAgent)
            respondText(ComicVineSamples.ISSUE, ContentType.Application.Json)
        }

        // When
        val issue = assertNotNull(assertIs<Result.Success<ComicVineIssue?>>(client(base).issue(1137136)).value)

        // Then: accents and curly quotes survive the trip
        assertTrue("League’s only chance" in issue.description.orEmpty())
        assertEquals("Longbox/1.0 (test)", userAgent)
        assertTrue(seen.single().startsWith("/api/issue/4000-1137136/?api_key=s3cret-key&"))
    }

    @Test
    fun testARedirectIsNotFollowedWithTheKey() = runBlocking {
        // Given: ComicVine answering with a redirect, as its firewall can
        val base = comicVine { respondRedirect("/elsewhere") }

        // When
        val result = client(base).issue(1)

        // Then: nothing went to the new address, and an answer that isn't JSON switches ComicVine off
        assertEquals(Result.Failure(ApplicationError.Unauthorized), result)
        assertEquals(1, seen.size)
        assertNotNull(guard.reason)
        Unit
    }

    @Test
    fun testAConnectionDroppedMidRequestIsOfflineAndNotRetried() = runBlocking {
        // Given: a request answered on a kept-alive connection
        val server = DroppedConnections(ComicVineSamples.ISSUE)
        val client = client("${server.url}/api/")
        client.issue(1137136)

        // When: the next request goes out on the same connection, and the server drops it
        val result = client.issue(2)
        server.close()

        // Then: Offline after one try, and ComicVine is still on
        assertEquals(Result.Failure(ApplicationError.Offline), result)
        assertEquals(2, server.requestCount)
        assertEquals(null, guard.reason)
    }

    @Test
    fun testNothingListeningIsOffline() = runBlocking {
        // Given: a port nothing listens on
        val port = ServerSocket(0).use { it.localPort }

        // When / Then
        assertEquals(Result.Failure(ApplicationError.Offline), client("http://127.0.0.1:$port/api/").issue(1))
    }
}
