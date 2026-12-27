package com.guturner.longbox.server.marketplace.clients.ebay

import com.guturner.longbox.server.common.EbayConfig
import com.guturner.longbox.server.common.ReportedUsage
import com.guturner.longbox.server.marketplace.clients.ebay.dtos.EbayRate
import com.guturner.longbox.server.marketplace.clients.ebay.dtos.EbayRateLimit
import com.guturner.longbox.server.marketplace.clients.ebay.dtos.EbayRateLimitResource
import com.guturner.longbox.server.marketplace.clients.ebay.dtos.EbayRateLimitsResponse
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** eBay's own count of its Browse limits, for the API Monitor (FEAT-40). */
class EbayAnalyticsClientTest {

    private val config = EbayConfig(clientId = "Guy-Longbox-PRD-abc", clientSecret = "PRD-s3cret", marketplaceId = "EBAY_US", requestsPerDay = 100)
    private var clock = Instant.parse("2026-12-20T12:00:00Z").toEpochMilli()
    private val guard = EbayCredentialGuard()

    private var tokenStatus = HttpStatusCode.OK

    private val usageRequests = mutableListOf<HttpRequestData>()

    /** What getRateLimits answers; replace per test. */
    private var analytics: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData = { json(BROWSE_USAGE) }

    private val http = HttpClient(
        MockEngine { request ->
            if (request.url.encodedPath.endsWith("/oauth2/token")) {
                json("""{"access_token":"v^1.1#token-1","expires_in":7200,"token_type":"Application Access Token"}""", tokenStatus)
            } else {
                usageRequests += request
                analytics(this, request)
            }
        },
    ) {
        expectSuccess = false
        install(ContentNegotiation) { json(EbayBrowseClient.json) }
    }

    private val client = EbayAnalyticsClient(config, EbayTokenProvider(config, http, guard), guard, http, nowMillis = { clock }, cacheMillis = 60_000)

    private fun MockRequestHandleScope.json(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK,
    ) = respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))

    @Test
    fun testReportsTheBrowseDailyLimit() = runTest {
        // When
        val reported = client.reported()

        // Then: asked for the Buy API's Browse limits, with the app token
        assertEquals(listOf(ReportedUsage(86_400, 5_000, 4_950, Instant.parse("2026-12-21T07:00:00Z").toEpochMilli())), reported)
        val request = usageRequests.single()
        assertEquals("/developer/analytics/v1_beta/rate_limit/", request.url.encodedPath)
        assertEquals("buy", request.url.parameters["api_context"])
        assertEquals("browse", request.url.parameters["api_name"])
        assertEquals("Bearer v^1.1#token-1", request.headers[HttpHeaders.Authorization])
    }

    @Test
    fun testTheAnswerIsKeptAWhile() = runTest {
        // When: asked twice within the cache, then after it
        client.reported()
        client.reported()
        clock += 60_000
        client.reported()

        // Then
        assertEquals(2, usageRequests.size)
    }

    @Test
    fun testARefusedCallIsNeverRepeated() = runTest {
        // Given: a keyset that can't use the Analytics API
        analytics = { json("", HttpStatusCode.Forbidden) }

        // When
        val first = client.reported()
        clock += 10 * 60_000
        val second = client.reported()

        // Then: the monitor counts eBay calls itself instead
        assertEquals(emptyList(), first)
        assertEquals(emptyList(), second)
        assertEquals(1, usageRequests.size)
    }

    @Test
    fun testAFailingCallWaitsOutTheCacheBeforeTryingAgain() = runTest {
        // Given
        analytics = { json("", HttpStatusCode.ServiceUnavailable) }

        // When
        client.reported()
        client.reported()

        // Then
        assertEquals(1, usageRequests.size)
    }

    @Test
    fun testNothingIsAskedOnceEbayIsSwitchedOff() = runTest {
        // Given
        guard.reject("Browse API said HTTP 403")

        // When
        val reported = client.reported()

        // Then
        assertEquals(emptyList(), reported)
        assertTrue(usageRequests.isEmpty())
    }

    @Test
    fun testOnlyBrowseRatesAreTaken() {
        // Given: eBay lists other APIs, and a rate without a window
        val response = EbayRateLimitsResponse(
            listOf(
                EbayRateLimit(
                    "buy",
                    "Browse",
                    "v1",
                    listOf(EbayRateLimitResource("buy.browse", listOf(EbayRate(count = 60, limit = 5_000, timeWindow = 86_400), EbayRate(limit = 1)))),
                ),
                EbayRateLimit(
                    "sell",
                    "Fulfillment",
                    "v1",
                    listOf(EbayRateLimitResource("sell.fulfillment", listOf(EbayRate(limit = 250_000, remaining = 1, timeWindow = 86_400)))),
                ),
            ),
        )

        // When
        val usage = EbayAnalyticsClient.usageOf(response)

        // Then: remaining worked out from the count when it's missing
        assertEquals(listOf(ReportedUsage(86_400, 5_000, 4_940, null)), usage)
    }

    private companion object {
        val BROWSE_USAGE =
            """
            {"rateLimits":[{"apiContext":"buy","apiName":"Browse","apiVersion":"v1","resources":[
              {"name":"buy.browse","rates":[{"count":50,"limit":5000,"remaining":4950,"reset":"2026-12-21T07:00:00.000Z","timeWindow":86400}]}
            ]}]}
            """.trimIndent()
    }

    @Test
    fun testTroubleReachingEbayMeansNoCountFromIt() = runTest {
        // Given: eBay down, answering nonsense, or not giving out a token
        analytics = { throw IOException("connection reset") }

        // When / Then
        assertEquals(emptyList(), client.reported())

        // When / Then
        tokenStatus = HttpStatusCode.ServiceUnavailable
        assertEquals(emptyList(), EbayAnalyticsClient(config, EbayTokenProvider(config, http, guard), guard, http, nowMillis = { clock }).reported())
        assertEquals(1, usageRequests.size, "Nothing is asked without a token")
    }

    @Test
    fun testRatesMissingAPartAreWorkedOutOrLeftOut() {
        // Given
        val rates = listOf(
            EbayRate(timeWindow = 86_400, limit = 5_000, count = 50),
            EbayRate(timeWindow = 3_600, limit = 500, reset = "tomorrow"),
            EbayRate(timeWindow = 60, remaining = 10),
            EbayRate(limit = 5_000, remaining = 10),
        )

        // When
        val usage = EbayAnalyticsClient.usageOf(
            EbayRateLimitsResponse(listOf(EbayRateLimit(apiName = null, resources = listOf(EbayRateLimitResource("buy.browse", rates))))),
        )

        // Then: the calls left follow from the calls made; without a limit or window there's nothing to show
        assertEquals(listOf(ReportedUsage(86_400, 5_000, 4_950, null)), usage)
    }

    @Test
    fun testAnAnswerItCantReadMeansNoCountFromEbay() = runTest {
        // Given
        analytics = { json("""{"rateLimits": "many"}""") }

        // When / Then
        assertEquals(emptyList(), client.reported())
    }
}
