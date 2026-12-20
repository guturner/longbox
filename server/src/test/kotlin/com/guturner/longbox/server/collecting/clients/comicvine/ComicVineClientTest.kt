package com.guturner.longbox.server.collecting.clients.comicvine

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.server.collecting.clients.comicvine.dtos.ComicVineRef
import com.guturner.longbox.server.common.ComicVineConfig
import com.guturner.longbox.server.common.CredentialGuard
import com.guturner.longbox.server.common.RateLimiter
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ComicVineClientTest {

    private val requests = mutableListOf<HttpRequestData>()
    private val guard = CredentialGuard("ComicVine")
    private var answer: MockRequestHandleScope.(HttpRequestData) -> HttpResponseData = { json(ComicVineSamples.ISSUE) }
    private var clock = 0L

    /** What the client counted for the API Monitor (FEAT-40). */
    private val counted = mutableListOf<Pair<String, ApiRequestOutcome>>()

    private fun client(requestsPerHour: Int = 100) = ComicVineClient(
        ComicVineConfig(apiKey = "s3cret-key", userAgent = "Longbox/1.0 (test)"),
        ComicVineLimits(requestsPerHour = requestsPerHour, backgroundRequestsPerHour = 0),
        guard = guard,
        http = HttpClient(
            MockEngine { request ->
                requests += request
                answer(request)
            },
        ) { expectSuccess = false },
        pace = RateLimiter(listOf(RateLimiter.Window(1_500, 1, waits = true)), nowMillis = { clock }, sleep = { clock += it }),
        budget = { RateLimiter(listOf(RateLimiter.Window(RateLimiter.HOUR, requestsPerHour, waits = false)), nowMillis = { clock }) },
        nowMillis = { clock },
        usage = { _, resource, outcome -> counted += resource to outcome },
    )

    private fun MockRequestHandleScope.json(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK,
    ) = respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))

    @Test
    fun testReadsAnIssue() = runTest {
        // When
        val issue = assertNotNull((client().issue(1137136) as Result.Success).value)

        // Then
        assertEquals(1137136, issue.id)
        assertNull(issue.deck)
        assertEquals(listOf(ComicVineRef(61292, "\"Justice League\" DC K.O.")), issue.storyArcCredits)
        assertTrue(issue.description!!.startsWith("<p><em>DC'S MAJOR 2025 EVENT"))
    }

    @Test
    fun testAsksForJustTheFieldsItUses() = runTest {
        // When
        client().issue(1137136)

        // Then: the key goes in the query string, as ComicVine requires, with the client named
        val request = requests.single()
        assertEquals("comicvine.gamespot.com", request.url.host)
        assertEquals("/api/issue/4000-1137136/", request.url.encodedPath)
        assertEquals("s3cret-key", request.url.parameters["api_key"])
        assertEquals("json", request.url.parameters["format"])
        assertEquals("id,name,issue_number,deck,description,story_arc_credits,character_credits,site_detail_url", request.url.parameters["field_list"])
        assertEquals("Longbox/1.0 (test)", request.headers[HttpHeaders.UserAgent])
    }

    @Test
    fun testReadsAStoryArc() = runTest {
        // Given
        answer = { json(ComicVineSamples.STORY_ARC) }

        // When
        val arc = assertNotNull((client().storyArc(61292) as Result.Success).value)

        // Then
        assertEquals("/api/story_arc/4045-61292/", requests.single().url.encodedPath)
        assertEquals("\"Justice League\" DC K.O.", arc.name)
        assertTrue(arc.deck!!.startsWith("DC greatest Heroes"))
    }

    @Test
    fun testSomethingComicVineDoesntHaveIsNull() = runTest {
        // Given
        answer = { json(ComicVineSamples.NOT_FOUND, HttpStatusCode.NotFound) }

        // When / Then
        assertEquals(Result.Success(null), client().issue(1))
        assertEquals(Result.Success(null), client().storyArc(1))
    }

    @Test
    fun testABadKeyStopsEveryRequestAfterIt() = runTest {
        // Given: the answer ComicVine really sends for a bad key
        answer = { json(ComicVineSamples.BAD_KEY, HttpStatusCode.Unauthorized) }
        val client = client()

        // When
        val first = client.issue(1137136)
        val second = client.storyArc(61292)

        // Then: one request only, ever
        assertEquals(Result.Failure(ApplicationError.Unauthorized), first)
        assertEquals(Result.Failure(ApplicationError.Unauthorized), second)
        assertEquals(1, requests.size)
        assertTrue(guard.reason!!.contains("API key was refused"))
    }

    @Test
    fun testABadKeyIsCaughtEvenWithHttp200() = runTest {
        // Given
        answer = { json(ComicVineSamples.BAD_KEY) }

        // When / Then
        assertEquals(Result.Failure(ApplicationError.Unauthorized), client().issue(1))
        assertNotNull(guard.reason)
    }

    @Test
    fun testForbiddenStopsRequests() = runTest {
        // Given
        answer = { json(ComicVineSamples.ISSUE, HttpStatusCode.Forbidden) }

        // When / Then
        assertEquals(Result.Failure(ApplicationError.Unauthorized), client().issue(1))
        assertNotNull(guard.reason)
    }

    @Test
    fun testTheFirewallsBlockPageStopsEveryRequest() = runTest {
        // Given: an HTML page instead of JSON
        answer = { respond(ComicVineSamples.BLOCK_PAGE, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/html")) }
        val client = client()

        // When
        val first = client.issue(1)
        client.issue(2)

        // Then: retrying a blocked IP is how it gets banned
        assertEquals(Result.Failure(ApplicationError.Unauthorized), first)
        assertEquals(1, requests.size)
        assertTrue(guard.reason!!.contains("isn't JSON"))
    }

    @Test
    fun testAServerErrorPageIsPassingTrouble() = runTest {
        // Given
        answer = { respond("<html>502 Bad Gateway</html>", HttpStatusCode.BadGateway) }
        val client = client()

        // When
        val first = client.issue(1)
        client.issue(2)

        // Then: not blocked, so the next request still goes
        assertEquals(Result.Failure(ApplicationError.Unexpected("ComicVine HTTP 502")), first)
        assertNull(guard.reason)
        assertEquals(2, requests.size)
    }

    @Test
    fun testSlowDownRestsThatResourceForAnHour() = runTest {
        // Given
        answer = { json(ComicVineSamples.RATE_LIMITED, HttpStatusCode(420, "Enhance Your Calm")) }
        val client = client()

        // When
        val first = client.issue(1)
        answer = { json(ComicVineSamples.ISSUE) }
        val resting = client.issue(2)
        val arc = client.storyArc(3)

        // Then: issues are refused at once, never waited on, while arcs have their own budget
        assertEquals(Result.Failure(ApplicationError.RateLimited(3_600)), first)
        assertEquals(Result.Failure(ApplicationError.RateLimited(3_600)), resting)
        assertIs<Result.Success<*>>(arc)
        assertEquals(2, requests.size)
    }

    @Test
    fun testARestedResourceComesBackAfterAnHour() = runTest {
        // Given
        answer = { json(ComicVineSamples.RATE_LIMITED) }
        val client = client()
        client.issue(1)

        // When
        clock += RateLimiter.HOUR
        answer = { json(ComicVineSamples.ISSUE) }

        // Then
        assertIs<Result.Success<*>>(client.issue(2))
    }

    @Test
    fun testASpentBudgetIsRefusedWithoutAsking() = runTest {
        // Given
        val client = client(requestsPerHour = 1)

        // When
        client.issue(1)
        val second = client.issue(2)

        // Then
        assertEquals(Result.Failure(ApplicationError.RateLimited(3_600)), second)
        assertEquals(1, requests.size)
    }

    @Test
    fun testRequestsArePaced() = runTest {
        // When
        val client = client()
        client.issue(1)
        client.issue(2)

        // Then
        assertEquals(1_500L, clock)
    }

    @Test
    fun testOfflineIsOffline() = runTest {
        // Given
        answer = { throw IOException("no route to host") }

        // When / Then
        assertEquals(Result.Failure(ApplicationError.Offline), client().issue(1))
        assertNull(guard.reason)
    }

    @Test
    fun testAnUnknownStatusIsUnexpected() = runTest {
        // Given
        answer = { json("""{"error":"Filter Error","status_code":104,"results":[]}""") }

        // When / Then
        assertEquals(Result.Failure(ApplicationError.Unexpected("ComicVine status 104: Filter Error")), client().issue(1))
    }

    @Test
    fun testAnAnswerItCantReadIsUnexpected() = runTest {
        // Given: an OK status with results that aren't an issue
        answer = { json("""{"error":"OK","status_code":1,"results":[1,2,3]}""") }

        // When / Then
        assertEquals(Result.Failure(ApplicationError.Unexpected("ComicVine sent an answer Longbox can't read (issue)")), client().issue(1))
    }

    @Test
    fun testSearchesStoryArcs() = runTest {
        // Given
        answer = { json(ComicVineSamples.SEARCH) }

        // When
        val found = assertIs<Result.Success<List<ComicVineRef>>>(client().searchStoryArcs("  owls <script>: night, "))

        // Then: the story arc list, filtered by name, with only plain characters and no filter separators
        assertEquals(3, found.value.size)
        val request = requests.single()
        assertEquals("/api/story_arcs/", request.url.encodedPath)
        assertEquals("name:owls script night", request.url.parameters["filter"])
        assertEquals("id,name", request.url.parameters["field_list"])
        assertEquals(null, request.url.parameters["query"])
    }

    @Test
    fun testASearchOfNothingAsksNothing() = runTest {
        assertEquals(Result.Success(emptyList()), client().searchStoryArcs("<<>>"))
        assertEquals(Result.Success(emptyList()), client().searchStoryArcs(" :, "))
        assertTrue(requests.isEmpty())
    }

    @Test
    fun testASearchFailurePassesThrough() = runTest {
        // Given
        answer = { json(ComicVineSamples.BAD_KEY) }

        // When / Then
        assertEquals(Result.Failure(ApplicationError.Unauthorized), client().searchStoryArcs("owls"))
    }

    @Test
    fun testCleanQuery() {
        assertEquals("Batman & Robin: Year One - Duos", ComicVineClient.cleanQuery(" Batman  & Robin: Year One - Duos "))
        assertEquals("a b", ComicVineClient.cleanQuery("a<b"))
        assertEquals(100, ComicVineClient.cleanQuery("x".repeat(500)).length)
    }

    @Test
    fun testLimitsStayUnderComicVines() {
        assertFailsWith<IllegalArgumentException> { ComicVineLimits(requestsPerHour = 200) }
        assertFailsWith<IllegalArgumentException> { ComicVineLimits(requestsPerHour = 0) }
        assertFailsWith<IllegalArgumentException> { ComicVineLimits(requestsPerHour = 100, backgroundRequestsPerHour = 101) }
        assertFailsWith<IllegalArgumentException> { ComicVineLimits(backgroundRequestsPerHour = -1) }
    }

    @Test
    fun testTheDefaultClientIsBuilt() {
        ComicVineClient.defaultHttpClient().close()
        ComicVineClient(ComicVineConfig("k", "ua"), ComicVineLimits())
    }

    @Test
    fun testEveryRequestIsCountedForTheMonitor() = runTest {
        // Given: two issue lookups a hour allowed (FEAT-40)
        val client = client(requestsPerHour = 2)

        // When: one found, one rate limited, then the issue budget is spent; an arc search still goes
        client.issue(1)
        answer = { json(ComicVineSamples.RATE_LIMITED) }
        client.issue(2)
        client.issue(3)
        answer = { json(ComicVineSamples.SEARCH) }
        client.searchStoryArcs("court of owls")

        // Then: ComicVine says nothing of its budget, so these counts are all the monitor has
        assertEquals(
            listOf(
                "issue" to ApiRequestOutcome.SUCCEEDED,
                "issue" to ApiRequestOutcome.RATE_LIMITED,
                "issue" to ApiRequestOutcome.HELD_BACK,
                "story_arcs" to ApiRequestOutcome.SUCCEEDED,
            ),
            counted,
        )
    }

    @Test
    fun testABlockPageIsCountedAsFailed() = runTest {
        // Given
        answer = { respond(ComicVineSamples.BLOCK_PAGE, HttpStatusCode.Forbidden, headersOf(HttpHeaders.ContentType, "text/html")) }

        // When
        client().issue(1)

        // Then
        assertEquals(listOf("issue" to ApiRequestOutcome.FAILED), counted)
    }
}
