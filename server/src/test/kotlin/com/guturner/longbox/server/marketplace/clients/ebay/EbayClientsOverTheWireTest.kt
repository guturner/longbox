package com.guturner.longbox.server.marketplace.clients.ebay

import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.server.DroppedConnections
import com.guturner.longbox.server.common.EbayConfig
import com.guturner.longbox.server.common.RateLimiter
import com.guturner.longbox.server.marketplace.clients.ebay.dtos.EbaySearchResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.netty.NettyApplicationEngine
import io.ktor.server.request.header
import io.ktor.server.request.receiveText
import io.ktor.server.request.uri
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.runBlocking
import java.net.ServerSocket
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * eBay's token and Browse clients with their real OkHttp engine, over real sockets. The other eBay tests swap the
 * engine for a fake, so what OkHttp itself does is checked here: that the form and its credentials arrive as eBay
 * expects them, and that every request eBay counts is one Longbox chose to send.
 */
class EbayClientsOverTheWireTest {
    private val searches = CopyOnWriteArrayList<String>()
    private val guard = EbayCredentialGuard()
    private var server: EmbeddedServer<NettyApplicationEngine, NettyApplicationEngine.Configuration>? = null

    @AfterTest
    fun tearDown() {
        server?.stop(0, 0)
    }

    /** Starts a stand-in eBay and returns its API root. */
    private fun ebay(
        token: suspend ApplicationCall.() -> Unit = { respondText(TOKEN, ContentType.Application.Json) },
        search: suspend ApplicationCall.() -> Unit,
    ): String {
        val started = embeddedServer(Netty, port = 0, host = "127.0.0.1") {
            routing {
                post("/identity/v1/oauth2/token") { call.token() }
                get("/buy/browse/v1/item_summary/search") {
                    searches += call.request.uri
                    call.search()
                }
            }
        }.start()
        server = started
        return "http://127.0.0.1:${runBlocking { started.engine.resolvedConnectors().single().port }}"
    }

    private fun browse(baseUrl: String): EbayBrowseClient {
        val config = EbayConfig("ebay-id", "ebay-s3cret", "EBAY_US", requestsPerDay = 100, baseUrl = baseUrl)
        val http = EbayBrowseClient.defaultHttpClient()
        return EbayBrowseClient(
            config,
            EbayTokenProvider(config, http, guard),
            RateLimiter(listOf(RateLimiter.Window(RateLimiter.MINUTE, 100, waits = false))),
            guard,
            http,
        )
    }

    @Test
    fun testARealRoundTripMintsATokenAndSearchesWithIt() = runBlocking {
        // Given
        var credentials: String? = null
        var form: String? = null
        var searchedWith: String? = null
        val base = ebay(
            token = {
                credentials = request.header(HttpHeaders.Authorization)
                form = receiveText()
                respondText(TOKEN, ContentType.Application.Json)
            },
        ) {
            searchedWith = request.header(HttpHeaders.Authorization)
            respondText("""{"itemSummaries":[{"title":"Batman #150 – Café Variant"}]}""", ContentType.Application.Json)
        }

        // When
        val found = assertIs<Result.Success<EbaySearchResponse>>(
            browse(base).search("Batman 150", withAspects = false, sellers = listOf("tfaw", "mycomicshop")),
        ).value

        // Then
        assertEquals("Basic " + Base64.getEncoder().encodeToString("ebay-id:ebay-s3cret".toByteArray()), credentials)
        assertTrue("grant_type=client_credentials" in form.orEmpty(), form)
        assertEquals("Bearer app-token", searchedWith)
        assertEquals(listOf("Batman #150 – Café Variant"), found.itemSummaries.map { it.title })
        assertTrue("s3cret" !in searches.single(), "Secrets never go in URLs")
    }

    @Test
    fun testTooManyRequestsWithRetryAfterIsReadOffTheWire() = runBlocking {
        // Given
        val base = ebay {
            response.header(HttpHeaders.RetryAfter, "120")
            respondText("", status = HttpStatusCode.TooManyRequests)
        }

        // When
        val result = browse(base).search("Batman 150", withAspects = false)

        // Then: a passing limit, so eBay stays on
        assertEquals(Result.Failure(EbayErrors.rateLimited(120)), result)
        assertNull(guard.reason)
    }

    @Test
    fun testAConnectionDroppedMidSearchIsUnreachableAndNotRetried() = runBlocking {
        // Given: a token and a search answered on a kept-alive connection
        val server = DroppedConnections(TOKEN, """{"itemSummaries":[]}""")
        val browse = browse(server.url)
        browse.search("Batman 150", withAspects = false)

        // When: the next search goes out on the same connection, and the server drops it
        val result = browse.search("Batman 151", withAspects = false)
        server.close()

        // Then: one try, since eBay counts every search against the day's limit
        assertEquals(Result.Failure(EbayErrors.unreachable()), result)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun testNothingListeningIsUnreachableAndKeepsEbayOn() = runBlocking {
        // Given: a port nothing listens on
        val port = ServerSocket(0).use { it.localPort }

        // When
        val result = browse("http://127.0.0.1:$port").search("Batman 150", withAspects = false)

        // Then
        assertEquals(Result.Failure(EbayErrors.unreachable()), result)
        assertNull(guard.reason)
    }

    private companion object {
        const val TOKEN = """{"access_token":"app-token","expires_in":7200,"token_type":"Application Access Token"}"""
    }
}
