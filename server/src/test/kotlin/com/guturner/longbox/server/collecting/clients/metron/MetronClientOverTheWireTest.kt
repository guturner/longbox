package com.guturner.longbox.server.collecting.clients.metron

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.server.DroppedConnections
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronIssueListItem
import com.guturner.longbox.server.collecting.clients.metron.entities.MetronRateLimiter
import com.guturner.longbox.server.common.MetronConfig
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.netty.NettyApplicationEngine
import io.ktor.server.request.header
import io.ktor.server.request.uri
import io.ktor.server.response.header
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
import kotlin.test.assertTrue

/**
 * The Metron client with its real OkHttp engine against a stand-in Metron on this machine, over real sockets.
 * [MetronClientTest] swaps the engine for a fake, so these are where what OkHttp itself does is checked: that a
 * dropped connection isn't quietly retried, and that headers and paging survive a real round trip.
 */
class MetronClientOverTheWireTest {
    private val config = MetronConfig("guy", "s3cret", "Longbox/1.0 (test)", requestsPerMinute = 18, requestsPerDay = 4_500)
    private val seen = CopyOnWriteArrayList<String>()
    private var server: EmbeddedServer<NettyApplicationEngine, NettyApplicationEngine.Configuration>? = null

    @AfterTest
    fun tearDown() {
        server?.stop(0, 0)
    }

    /** Starts a stand-in Metron and returns its API root. */
    private fun metron(answer: suspend io.ktor.server.application.ApplicationCall.() -> Unit): String {
        val started = embeddedServer(Netty, port = 0, host = "127.0.0.1") {
            routing {
                get("{...}") {
                    seen += call.request.uri
                    call.answer()
                }
            }
        }.start()
        server = started
        val port = runBlocking { started.engine.resolvedConnectors().single().port }
        return "http://127.0.0.1:$port/api/"
    }

    private fun client(baseUrl: String) = MetronClient(config, MetronRateLimiter(perMinute = 100, perDay = 100), baseUrl = baseUrl)

    @Test
    fun testARealRoundTripCarriesTheCredentialsAndParsesThePage() = runBlocking {
        // Given
        var authorization: String? = null
        val base = metron {
            authorization = request.header(HttpHeaders.Authorization)
            respondText(
                """{"count":1,"next":null,"results":[{"id":140000,"number":"1","series":{"id":9000,"name":"Absolute Batman"}}]}""",
                ContentType.Application.Json,
            )
        }

        // When
        val result = client(base).issuesByUpc("75960609558200111")

        // Then
        assertEquals(listOf(140_000L), assertIs<Result.Success<List<MetronIssueListItem>>>(result).value.map { it.id })
        assertEquals(listOf("/api/issue/?upc=75960609558200111"), seen)
        assertTrue(authorization!!.startsWith("Basic "))
    }

    @Test
    fun testNextPagesAreFollowedOnlyOnMetronItself() = runBlocking {
        // Given: page two is on the same host; page three points somewhere else
        lateinit var base: String
        base = metron {
            val next = when (request.queryParameters["page"]) {
                null -> "\"${base}issue/?page=2\""
                "2" -> "\"http://169.254.169.254/api/issue/?page=3\""
                else -> "null"
            }
            respondText("""{"count":3,"next":$next,"results":[{"id":${seen.size},"number":"1","series":{"id":1,"name":"S"}}]}""", ContentType.Application.Json)
        }

        // When
        val result = client(base).releases("2026-12-16", "2026-12-22", "DC Comics")

        // Then: two pages read, and the link off Metron never followed
        assertEquals(2, assertIs<Result.Success<List<MetronIssueListItem>>>(result).value.size)
        assertEquals(2, seen.size)
    }

    @Test
    fun testTooManyRequestsWithRetryAfterIsReadOffTheWire() = runBlocking {
        // Given
        val base = metron {
            response.header(HttpHeaders.RetryAfter, "120")
            respondText("", status = HttpStatusCode.TooManyRequests)
        }

        // When
        val result = client(base).issue(1)

        // Then
        assertEquals(Result.Failure(ApplicationError.RateLimited(120)), result)
    }

    @Test
    fun testAConnectionDroppedMidRequestIsOfflineAndNotRetried() = runBlocking {
        // Given: a request answered on a kept-alive connection
        val server = DroppedConnections("""{"count":0,"next":null,"results":[]}""")
        val client = client("${server.url}/api/")
        client.issuesByUpc("75960609558200111")

        // When: the next request goes out on the same connection, and the server drops it
        val result = client.issue(2)
        server.close()

        // Then: Offline after one try
        assertEquals(Result.Failure(ApplicationError.Offline), result)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun testNothingListeningIsOffline() = runBlocking {
        // Given: a port nothing listens on
        val port = ServerSocket(0).use { it.localPort }

        // When
        val result = client("http://127.0.0.1:$port/api/").issue(1)

        // Then
        assertEquals(Result.Failure(ApplicationError.Offline), result)
    }
}
