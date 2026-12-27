package com.guturner.longbox.server.marketplace.clients.ebay

import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.server.collecting.clients.metron.entities.MetronRateLimiter
import com.guturner.longbox.server.common.EbayConfig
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
import java.io.IOException
import java.time.Instant
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EbayBrowseClientTest {

    private val config = EbayConfig(clientId = "Guy-Longbox-PRD-abc", clientSecret = "PRD-s3cret", marketplaceId = "EBAY_US", requestsPerDay = 100)

    private var now = Instant.parse("2026-12-11T12:00:00Z")
    private val guard = EbayCredentialGuard()

    private val tokenRequests = mutableListOf<HttpRequestData>()
    private val searchRequests = mutableListOf<HttpRequestData>()

    /** What eBay's token endpoint answers; replace per test. */
    private var tokenEndpoint: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
        { json("""{"access_token":"v^1.1#token-1","expires_in":7200,"token_type":"Application Access Token"}""") }

    /** What the Browse API answers; replace per test. */
    private var browse: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData = { json("""{"itemSummaries":[]}""") }

    private val http = HttpClient(
        MockEngine { request ->
            if (request.url.encodedPath.endsWith("/oauth2/token")) {
                tokenRequests += request
                tokenEndpoint(this, request)
            } else {
                searchRequests += request
                browse(this, request)
            }
        },
    ) {
        expectSuccess = false
        install(ContentNegotiation) { json(EbayBrowseClient.json) }
    }

    private val tokens = EbayTokenProvider(config, http, guard, now = { now })

    /** What the client counted for the API Monitor (FEAT-40). */
    private val counted = mutableListOf<ApiRequestOutcome>()

    private fun client(perDay: Int = 100) = EbayBrowseClient(
        config,
        tokens,
        MetronRateLimiter(perMinute = 100, perDay = perDay),
        guard,
        http,
        usage = { _, resource, outcome -> if (resource == EbayBrowseClient.RESOURCE) counted += outcome },
    )

    private fun MockRequestHandleScope.json(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK,
        extraHeaders: Map<String, String> = emptyMap(),
    ) = respond(
        content = body,
        status = status,
        headers = headersOf(*(mapOf(HttpHeaders.ContentType to "application/json") + extraHeaders).map { (k, v) -> k to listOf(v) }.toTypedArray()),
    )

    @Test
    fun testSearchSendsAnAppTokenAndTheComicsCategory() = runTest {
        // Given / When
        val result = client().search("Batman 150", withAspects = true)

        // Then
        assertIs<Result.Success<*>>(result)
        val token = tokenRequests.single()
        val basic = Base64.getEncoder().encodeToString("Guy-Longbox-PRD-abc:PRD-s3cret".toByteArray())
        assertEquals("Basic $basic", token.headers[HttpHeaders.Authorization])
        val search = searchRequests.single()
        assertEquals("Bearer v^1.1#token-1", search.headers[HttpHeaders.Authorization])
        assertEquals("EBAY_US", search.headers["X-EBAY-C-MARKETPLACE-ID"])
        assertEquals("Batman 150", search.url.parameters["q"])
        assertEquals("259104", search.url.parameters["category_ids"])
        assertEquals("MATCHING_ITEMS,ASPECT_REFINEMENTS", search.url.parameters["fieldgroups"])
        assertTrue("s3cret" !in search.url.toString(), "Secrets never go in URLs")
    }

    @Test
    fun testTokenIsReusedUntilItNearlyExpires() = runTest {
        // Given
        val client = client()

        // When: two searches an hour apart, then one after the token's two hours are nearly up
        client.search("Batman 150", withAspects = false)
        now = now.plusSeconds(3_600)
        client.search("Batman 151", withAspects = false)
        now = now.plusSeconds(3_400)
        client.search("Batman 152", withAspects = false)

        // Then: eBay allows 1,000 token mints a day, so one token serves until five minutes before it lapses
        assertEquals(2, tokenRequests.size)
        assertEquals(3, searchRequests.size)
    }

    @Test
    fun testRejectedKeysAreNeverSentAgain() = runTest {
        // Given: eBay says the client id or secret is wrong
        tokenEndpoint = { json("""{"error":"invalid_client"}""", HttpStatusCode.Unauthorized) }
        val client = client()

        // When: the user keeps trying
        val first = client.search("Batman 150", withAspects = false)
        val second = client.search("Batman 150", withAspects = false)
        now = now.plusSeconds(86_400)
        val nextDay = client.search("Batman 150", withAspects = false)

        // Then: one request with the bad keys, ever, so the server's IP isn't blocklisted
        assertEquals(1, tokenRequests.size)
        assertTrue(searchRequests.isEmpty())
        listOf(first, second, nextDay).forEach { assertEquals(Result.Failure(EbayErrors.credentialsRejected()), it) }
        assertNotNull(guard.reason)
    }

    @Test
    fun testAnInvalidScopeAlsoStopsTokenRequests() = runTest {
        // Given
        tokenEndpoint = { json("""{"error":"invalid_scope"}""", HttpStatusCode.BadRequest) }
        val client = client()

        // When
        client.search("Batman 150", withAspects = false)
        client.search("Batman 150", withAspects = false)

        // Then
        assertEquals(1, tokenRequests.size)
    }

    @Test
    fun testA401GetsOneFreshTokenThenStops() = runTest {
        // Given: eBay refuses every token, as it does for a keyset that's been disabled after minting
        browse = { json("""{"errors":[{"errorId":1001}]}""", HttpStatusCode.Unauthorized) }
        val client = client()

        // When
        val result = client.search("Batman 150", withAspects = false)
        client.search("Batman 150", withAspects = false)

        // Then: one retry with a fresh token, and nothing after the second refusal
        assertEquals(2, searchRequests.size)
        assertEquals(2, tokenRequests.size)
        assertEquals(Result.Failure(EbayErrors.credentialsRejected()), result)
    }

    @Test
    fun testAnExpiredTokenIsReplacedTransparently() = runTest {
        // Given: the first search finds the token expired early, the retry works
        var calls = 0
        browse = { if (calls++ == 0) json("{}", HttpStatusCode.Unauthorized) else json("""{"itemSummaries":[]}""") }

        // When
        val result = client().search("Batman 150", withAspects = false)

        // Then
        assertIs<Result.Success<*>>(result)
        assertNull(guard.reason, "One stale token isn't a credentials problem")
    }

    @Test
    fun testAForbiddenKeysetStopsEbayAtOnce() = runTest {
        // Given: a production keyset still disabled for the account deletion requirement
        browse = { json("""{"errors":[{"errorId":1100}]}""", HttpStatusCode.Forbidden) }
        val client = client()

        // When
        client.search("Batman 150", withAspects = false)
        client.search("Batman 150", withAspects = false)

        // Then
        assertEquals(1, searchRequests.size)
        assertNotNull(guard.reason)
    }

    @Test
    fun testRateLimitIsPassedOnAndHonoured() = runTest {
        // Given
        browse = { json("{}", HttpStatusCode.TooManyRequests, mapOf(HttpHeaders.RetryAfter to "120")) }

        // When
        val result = client().search("Batman 150", withAspects = false)

        // Then
        assertEquals(Result.Failure(EbayErrors.rateLimited(120)), result)
        assertNull(guard.reason)
    }

    @Test
    fun testDailyBudgetStopsSearchesBeforeEbayDoes() = runTest {
        // Given: a budget of one call
        val client = client(perDay = 1)

        // When
        client.search("Batman 150", withAspects = false)
        val second = client.search("Batman 151", withAspects = false)

        // Then
        assertEquals(1, searchRequests.size)
        assertEquals(Result.Failure(EbayErrors.dailyLimitReached()), second)
    }

    @Test
    fun testNetworkFailureWaitsBeforeTheNextTokenAttempt() = runTest {
        // Given: eBay's token endpoint is unreachable
        tokenEndpoint = { throw IOException("connection reset") }
        val client = client()

        // When: two quick attempts, then one after the cool-down
        client.search("Batman 150", withAspects = false)
        client.search("Batman 150", withAspects = false)
        now = now.plusSeconds(61)
        client.search("Batman 150", withAspects = false)

        // Then: not a credentials problem, but not hammered either
        assertEquals(2, tokenRequests.size)
        assertNull(guard.reason)
    }

    @Test
    fun testSellersFilterLimitsTheSearch() = runTest {
        // Given / When
        client().search("Batman 150", withAspects = false, sellers = listOf("mycomicshop", "tfaw"))

        // Then
        assertEquals("sellers:{mycomicshop|tfaw}", searchRequests.single().url.parameters["filter"])
    }

    @Test
    fun testNoKeywordsSearchesTheWholeCategory() = runTest {
        // Given / When
        client().search("", withAspects = false, sellers = listOf("tfaw"))

        // Then
        val request = searchRequests.single()
        assertNull(request.url.parameters["q"])
        assertEquals("259104", request.url.parameters["category_ids"])
    }

    @Test
    fun testAspectFilterIsWrittenTheWayEbayReadsIt() {
        // Given / When
        val value = EbayBrowseClient.aspectFilterValue(mapOf("Grade" to listOf("9.8 Near Mint/Mint", "9.6 Near Mint+")))

        // Then
        assertEquals("categoryId:259104,Grade:{9.8 Near Mint/Mint|9.6 Near Mint+}", value)
    }

    @Test
    fun testEverySearchIsCountedForTheMonitor() = runTest {
        // Given: two searches a day (FEAT-40)
        val client = client(perDay = 2)

        // When: one answered, one rate limited, then the day is spent
        client.search("batman", withAspects = false)
        browse = { json("", HttpStatusCode.TooManyRequests, mapOf(HttpHeaders.RetryAfter to "1")) }
        client.search("batman", withAspects = false)
        client.search("batman", withAspects = false)

        // Then
        assertEquals(listOf(ApiRequestOutcome.SUCCEEDED, ApiRequestOutcome.RATE_LIMITED, ApiRequestOutcome.HELD_BACK), counted)
    }

    @Test
    fun testTroubleAtEbayIsReportedAndCountedButNotHeldAgainstTheKeys() = runTest {
        // Given
        val client = client()

        // When: the connection drops, eBay errors, then eBay says slow down without saying for how long
        browse = { throw IOException("connection reset") }
        val dropped = client.search("Batman 150", withAspects = false)
        browse = { json("", HttpStatusCode.InternalServerError) }
        val errored = client.search("Batman 150", withAspects = false)
        browse = { json("", HttpStatusCode.TooManyRequests) }
        val slowed = client.search("Batman 150", withAspects = false)

        // Then
        assertEquals(Result.Failure(EbayErrors.unreachable()), dropped)
        assertEquals(Result.Failure(EbayErrors.unreachable()), errored)
        assertEquals(Result.Failure(EbayErrors.rateLimited(3_600)), slowed)
        assertEquals(listOf(ApiRequestOutcome.FAILED, ApiRequestOutcome.FAILED, ApiRequestOutcome.RATE_LIMITED), counted)
        assertNull(guard.reason)
    }

    @Test
    fun testATokenEndpointInTroubleWaitsBeforeTheNextAttempt() = runTest {
        // Given
        tokenEndpoint = { json("", HttpStatusCode.InternalServerError) }
        val client = client()

        // When
        val first = client.search("Batman 150", withAspects = false)
        client.search("Batman 150", withAspects = false)

        // Then
        assertEquals(Result.Failure(EbayErrors.unreachable()), first)
        assertEquals(1, tokenRequests.size)
        assertNull(guard.reason)
    }

    @Test
    fun testAGradeIsSentAsAnAspectFilter() = runTest {
        // When
        client().search("Batman 150", withAspects = false, aspectFilter = mapOf("Grade" to listOf("9.4 Near Mint")))

        // Then
        assertTrue("9.4 Near Mint" in searchRequests.single().url.parameters["aspect_filter"].orEmpty())
    }
}
