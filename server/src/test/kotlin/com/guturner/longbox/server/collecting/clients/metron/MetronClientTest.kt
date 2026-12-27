package com.guturner.longbox.server.collecting.clients.metron

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronArc
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronCreator
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronGeneric
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronIssue
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronIssueListItem
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronSeriesListItem
import com.guturner.longbox.server.collecting.clients.metron.entities.MetronRateLimiter
import com.guturner.longbox.server.common.MetronConfig
import com.guturner.longbox.server.common.ReportedUsage
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MetronClientTest {

    private val config = MetronConfig(
        username = "guy",
        password = "s3cret",
        userAgent = "Longbox/1.0 (test)",
        requestsPerMinute = 100,
        requestsPerDay = 100,
    )

    private var clock = 0L
    private val sleeps = mutableListOf<Long>()
    private fun limiter(perDay: Int = 100) = MetronRateLimiter(
        perMinute = 100,
        perDay = perDay,
        nowMillis = { clock },
        sleep = {
            sleeps += it
            clock += it
        },
    )

    /** Every request the client sent, in order. */
    private val requests = mutableListOf<HttpRequestData>()

    /** What Metron answers; replace per test. Defaults to an empty page. */
    private var metron: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData = { ok("""{"count":0,"next":null,"results":[]}""") }

    /** What the client counted for the API Monitor (FEAT-40). */
    private val counted = mutableListOf<Pair<String, ApiRequestOutcome>>()

    private fun client(limiter: MetronRateLimiter = limiter()) = MetronClient(
        config,
        limiter,
        usage = { _, resource, outcome -> counted += resource to outcome },
        http = HttpClient(
            MockEngine { request ->
                requests += request
                metron(this, request)
            },
        ) {
            expectSuccess = false
            install(ContentNegotiation) { json(MetronClient.json) }
        },
    )

    private fun MockRequestHandleScope.ok(
        json: String,
        extraHeaders: Map<String, String> = emptyMap(),
    ) = respond(
        content = json,
        status = HttpStatusCode.OK,
        headers = headersOf(*(mapOf(HttpHeaders.ContentType to "application/json") + extraHeaders).map { (k, v) -> k to listOf(v) }.toTypedArray()),
    )

    private fun MockRequestHandleScope.respondStatus(
        status: HttpStatusCode,
        extraHeaders: Map<String, String> = emptyMap(),
    ) = respond(
        content = "",
        status = status,
        headers = headersOf(*extraHeaders.map { (k, v) -> k to listOf(v) }.toTypedArray()),
    )

    private fun page(
        ids: List<Long>,
        next: String?,
    ) = """{"count":${ids.size},"next":${next?.let { "\"$it\"" } ?: "null"},"results":[${ids.joinToString(",") { listItem(it) }}]}"""

    private fun listItem(id: Long) = """{"id":$id,"number":"$id","series":{"id":9000,"name":"Absolute Batman"}}"""

    @Test
    fun testIssuesByUpcSendsAuthenticatedRequest() = runTest {
        // Given
        metron = { ok(page(listOf(140_000), next = null)) }

        // When
        val result = client().issuesByUpc("76194138548000111")

        // Then: the parsed results…
        val issues = assertIs<Result.Success<List<MetronIssueListItem>>>(result).value
        assertEquals(listOf(140_000L), issues.map { it.id })
        assertEquals("Absolute Batman", issues.single().series.name)

        // …from one request, with credentials in the Authorization header and never in the URL
        val request = requests.single()
        assertEquals("https://metron.cloud/api/issue/?upc=76194138548000111", request.url.toString())
        assertEquals("Basic " + Base64.getEncoder().encodeToString("guy:s3cret".toByteArray()), request.headers[HttpHeaders.Authorization])
        assertEquals("Longbox/1.0 (test)", request.headers[HttpHeaders.UserAgent])
        assertFalse("s3cret" in request.url.toString())
    }

    @Test
    fun testIssueDetailIsParsed() = runTest {
        // Given
        metron = {
            ok(
                """
                {"id":140000,"publisher":{"id":2,"name":"DC Comics"},
                 "series":{"id":9000,"name":"Absolute Batman","sort_name":"Absolute Batman","volume":1,"year_began":2024},
                 "number":"1","name":["The Zoo, Part One"],"store_date":"2024-10-09","upc":"76194138548000111",
                 "credits":[{"id":10,"creator":"Scott Snyder","role":[{"id":1,"name":"Writer"}]}],
                 "some_field_metron_added_later":true}
                """.trimIndent(),
            )
        }

        // When
        val result = client().issue(140_000)

        // Then: fields Metron adds later are ignored rather than breaking the lookup
        val issue = assertIs<Result.Success<MetronIssue?>>(result).value
        assertEquals("Absolute Batman", issue?.series?.name)
        assertEquals("2024-10-09", issue?.storeDate)
        assertEquals("Scott Snyder", issue?.credits?.single()?.creator)
        assertEquals("https://metron.cloud/api/issue/140000/", requests.single().url.toString())
    }

    @Test
    fun testMissingIssueIsNullNotAnError() = runTest {
        // Given
        metron = { respondStatus(HttpStatusCode.NotFound) }

        // When
        val result = client().issue(404)

        // Then
        assertEquals(Result.Success(null), result)
    }

    @Test
    fun testCreatorAndArcAreParsed() = runTest {
        // Given
        metron = { request ->
            when {
                "creator/" in request.url.encodedPath -> ok("""{"id":10,"name":"Scott Snyder","birth":"1976-01-01"}""")
                else -> ok("""{"id":77,"name":"The Zoo","desc":"Batman's first arc."}""")
            }
        }

        // When
        val creator = client().creator(10)
        val arc = client().arc(77)

        // Then
        assertEquals("Scott Snyder", assertIs<Result.Success<MetronCreator?>>(creator).value?.name)
        assertEquals("1976-01-01", assertIs<Result.Success<MetronCreator?>>(creator).value?.birth)
        assertEquals("The Zoo", assertIs<Result.Success<MetronArc?>>(arc).value?.name)
        assertEquals(listOf("/api/creator/10/", "/api/arc/77/"), requests.map { it.url.encodedPath })
    }

    @Test
    fun testReleasesFollowsNextPages() = runTest {
        // Given: a busy week spread over two pages
        metron = { request ->
            if (request.url.parameters["page"] == "2") {
                ok(page(listOf(3, 4), next = null))
            } else {
                ok(page(listOf(1, 2), next = "https://metron.cloud/api/issue/?page=2"))
            }
        }

        // When
        val result = client().releases("2024-10-06", "2024-10-12", "DC Comics")

        // Then
        assertEquals(listOf(1L, 2L, 3L, 4L), assertIs<Result.Success<List<MetronIssueListItem>>>(result).value.map { it.id })
        val first = requests.first().url
        assertEquals("2024-10-06", first.parameters["store_date_range_after"])
        assertEquals("2024-10-12", first.parameters["store_date_range_before"])
        assertEquals("DC Comics", first.parameters["publisher_name"])
    }

    @Test
    fun testReleasesStopsAfterFivePages() = runTest {
        // Given: an endless chain of pages
        var served = 0L
        metron = {
            served++
            ok(page(listOf(served), next = "https://metron.cloud/api/issue/?page=${served + 1}"))
        }

        // When
        val result = client().releases("2024-10-06", "2024-10-12", "DC Comics")

        // Then: capped, so one bad response can't spend the whole daily budget
        assertEquals(5, requests.size)
        assertEquals(5, assertIs<Result.Success<List<MetronIssueListItem>>>(result).value.size)
    }

    @Test
    fun testUpcLookupReadsOnlyOnePage() = runTest {
        // Given
        metron = { ok(page(listOf(1), next = "https://metron.cloud/api/issue/?page=2")) }

        // When
        client().issuesByUpc("76194138548000111")

        // Then
        assertEquals(1, requests.size)
    }

    @Test
    fun testNextLinkToAnotherHostIsNotFollowed() = runTest {
        // Given: a tampered or compromised response points pagination elsewhere
        metron = { ok(page(listOf(1), next = "https://evil.example/api/issue/?page=2")) }

        // When
        val result = client().releases("2024-10-06", "2024-10-12", "DC Comics")

        // Then: our credentials never go to another host (OWASP API10, unsafe consumption of APIs)
        assertEquals(1, requests.size)
        assertEquals(listOf(1L), assertIs<Result.Success<List<MetronIssueListItem>>>(result).value.map { it.id })
    }

    @Test
    fun testPlainHttpNextLinkIsNotFollowed() = runTest {
        // Given
        metron = { ok(page(listOf(1), next = "http://metron.cloud/api/issue/?page=2")) }

        // When
        client().releases("2024-10-06", "2024-10-12", "DC Comics")

        // Then: Basic auth is never sent unencrypted
        assertEquals(1, requests.size)
    }

    @Test
    fun testTooManyRequestsHonoursRetryAfter() = runTest {
        // Given
        metron = { respondStatus(HttpStatusCode.TooManyRequests, mapOf(HttpHeaders.RetryAfter to "120")) }
        val client = client()

        // When
        val result = client.issue(1)

        // Then: reported, and the next request waits it out
        assertEquals(Result.Failure(ApplicationError.RateLimited(120)), result)
        metron = { respondStatus(HttpStatusCode.NotFound) }
        client.issue(1)
        assertEquals(listOf(120_000L), sleeps)
    }

    @Test
    fun testTooManyRequestsWithoutRetryAfterWaitsAMinute() = runTest {
        // Given
        metron = { respondStatus(HttpStatusCode.TooManyRequests) }

        // When
        val result = client().issue(1)

        // Then
        assertEquals(Result.Failure(ApplicationError.RateLimited(60)), result)
    }

    @Test
    fun testExhaustedRemainingBudgetBacksOffEvenOnSuccess() = runTest {
        // Given: Metron says this was the last request until the window resets in 30 s
        val resetEpochSeconds = System.currentTimeMillis() / 1_000 + 30
        metron = { respondStatus(HttpStatusCode.NotFound, mapOf("X-RateLimit-Remaining" to "0", "X-RateLimit-Reset" to "$resetEpochSeconds")) }
        val client = client()

        // When
        client.issue(1)
        client.issue(2)

        // Then: the second request waited for the reset instead of earning a 429
        val waited = sleeps.single()
        assertTrue(waited in 29_000L..31_000L, "waited $waited ms")
    }

    @Test
    fun testRejectedCredentialsAreUnauthorized() = runTest {
        for (code in listOf(HttpStatusCode.Unauthorized, HttpStatusCode.Forbidden)) {
            // Given
            metron = { respondStatus(code) }

            // When
            val result = client().issue(1)

            // Then
            assertEquals(Result.Failure(ApplicationError.Unauthorized), result, "HTTP ${code.value}")
        }
    }

    @Test
    fun testNothingIsSentAgainOnceMetronRejectsTheCredentials() = runTest {
        // Given: Metron refuses our credentials, with more scans and searches still to come
        metron = { respondStatus(HttpStatusCode.Unauthorized) }
        val client = client()
        client.issuesByUpc("76194138548000111")

        // When: everything else the server would have asked Metron
        val results = listOf(
            client.issuesByUpc("76194138548000222"),
            client.issue(2),
            client.arcs("Court of Owls"),
            client.releases("2026-12-16", "2026-12-23", "DC Comics"),
        )

        // Then: one request with the bad credentials, never a second (repeating them is how the IP got blocklisted)
        assertEquals(1, requests.size)
        results.forEach { assertEquals(Result.Failure(ApplicationError.Unauthorized), it) }
    }

    @Test
    fun testServerErrorIsUnexpected() = runTest {
        // Given
        metron = { respondStatus(HttpStatusCode.BadGateway) }

        // When
        val result = client().issuesByUpc("76194138548000111")

        // Then
        assertEquals(Result.Failure(ApplicationError.Unexpected("Metron HTTP 502")), result)
    }

    @Test
    fun testNetworkFailureIsOffline() = runTest {
        // Given: the server's internet connection is down
        metron = { throw IOException("connection refused") }

        // When
        val result = client().issue(1)

        // Then
        assertEquals(Result.Failure(ApplicationError.Offline), result)
    }

    @Test
    fun testSpentDailyBudgetSendsNothing() = runTest {
        // Given
        val client = client(limiter(perDay = 0))

        // When
        val result = client.issuesByUpc("76194138548000111")

        // Then: refused locally for an hour, without a request
        assertEquals(Result.Failure(ApplicationError.RateLimited(3_600)), result)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun testFailureMidPaginationReturnsTheFailure() = runTest {
        // Given: the second page errors
        metron = { request ->
            if (request.url.parameters["page"] == "2") {
                respondStatus(HttpStatusCode.ServiceUnavailable)
            } else {
                ok(page(listOf(1), next = "https://metron.cloud/api/issue/?page=2"))
            }
        }

        // When
        val result = client().releases("2024-10-06", "2024-10-12", "DC Comics")

        // Then: no half-complete week
        assertEquals(Result.Failure(ApplicationError.Unexpected("Metron HTTP 503")), result)
    }

    @Test
    fun testPublishersSearchesByNameOnOnePage() = runTest {
        // Given
        metron = { ok("""{"count":1,"next":"https://metron.cloud/api/publisher/?page=2","results":[{"id":7,"name":"Image"}]}""") }

        // When
        val result = client().publishers("Image")

        // Then: the next page isn't followed; a type-ahead only needs the best matches
        assertEquals(listOf(MetronGeneric(7, "Image")), assertIs<Result.Success<List<MetronGeneric>>>(result).value)
        assertEquals("https://metron.cloud/api/publisher/?name=Image", requests.single().url.toString())
    }

    @Test
    fun testArcsSearchesByNameOnOnePage() = runTest {
        // Given
        metron = { ok("""{"count":1,"next":"https://metron.cloud/api/arc/?page=2","results":[{"id":42,"name":"Knightfall"}]}""") }

        // When
        val result = client().arcs("Knightfall")

        // Then
        assertEquals(listOf(MetronGeneric(42, "Knightfall")), assertIs<Result.Success<List<MetronGeneric>>>(result).value)
        assertEquals("https://metron.cloud/api/arc/?name=Knightfall", requests.single().url.toString())
    }

    @Test
    fun testSeriesSearchesByNameAndPublisher() = runTest {
        // Given
        val saga = """{"id":500,"series":"Saga (2012)","year_began":2012,"issue_count":72,"publisher":{"id":7,"name":"Image"}}"""
        metron = { ok("""{"count":1,"next":null,"results":[$saga]}""") }

        // When
        val result = client().series("Saga", publisherId = 7)

        // Then
        val series = assertIs<Result.Success<List<MetronSeriesListItem>>>(result).value.single()
        assertEquals(MetronSeriesListItem(500, "Saga (2012)", 2012, 72, MetronGeneric(7, "Image")), series)
        assertEquals("https://metron.cloud/api/series/?name=Saga&publisher_id=7", requests.single().url.toString())
    }

    @Test
    fun testSeriesWithBlankNameOnlyFiltersByPublisher() = runTest {
        // When
        client().series(" ", publisherId = 7)

        // Then
        assertEquals("https://metron.cloud/api/series/?publisher_id=7", requests.single().url.toString())
    }

    @Test
    fun testSeriesWithoutPublisherOnlyFiltersByName() = runTest {
        // When
        client().series("Saga")

        // Then
        assertEquals("https://metron.cloud/api/series/?name=Saga", requests.single().url.toString())
    }

    @Test
    fun testMetronsOwnCountsOfBothWindowsAreReported() = runTest {
        // Given: the headers Metron sends with every answer (FEAT-40)
        metron = {
            ok(
                """{"count":0,"next":null,"results":[]}""",
                mapOf(
                    "X-RateLimit-Burst-Limit" to "20",
                    "X-RateLimit-Burst-Remaining" to "17",
                    "X-RateLimit-Burst-Reset" to "1766232060",
                    "X-RateLimit-Sustained-Limit" to "5000",
                    "X-RateLimit-Sustained-Remaining" to "4983",
                    "X-RateLimit-Sustained-Reset" to "1766318400",
                ),
            )
        }
        val client = client()

        // When
        client.issuesByUpc("76194138525000111")

        // Then
        assertEquals(
            setOf(ReportedUsage(60, 20, 17, 1_766_232_060_000), ReportedUsage(86_400, 5_000, 4_983, 1_766_318_400_000)),
            client.reported().toSet(),
        )
    }

    @Test
    fun testNothingIsReportedBeforeMetronHasAnswered() = runTest {
        // Then
        assertEquals(emptyList(), client().reported())
    }

    @Test
    fun testASpentSustainedWindowBacksOff() = runTest {
        // Given: the day's budget is gone until the window resets in 30 s
        val resetEpochSeconds = System.currentTimeMillis() / 1_000 + 30
        metron = {
            respondStatus(
                HttpStatusCode.NotFound,
                mapOf("X-RateLimit-Sustained-Limit" to "5000", "X-RateLimit-Sustained-Remaining" to "0", "X-RateLimit-Sustained-Reset" to "$resetEpochSeconds"),
            )
        }
        val client = client()

        // When
        client.issue(1)
        client.issue(2)

        // Then
        val waited = sleeps.single()
        assertTrue(waited in 29_000L..31_000L, "waited $waited ms")
    }

    @Test
    fun testEveryRequestIsCountedByResourceAndOutcome() = runTest {
        // Given
        val client = client(limiter(perDay = 3))

        // When: a hit, a miss, a 429, then the day's budget is spent
        metron = { ok("""{"count":0,"next":null,"results":[]}""") }
        client.issuesByUpc("76194138525000111")
        metron = { respondStatus(HttpStatusCode.NotFound) }
        client.arc(7)
        metron = { respondStatus(HttpStatusCode.TooManyRequests, mapOf(HttpHeaders.RetryAfter to "1")) }
        client.creator(8)
        client.issue(9)

        // Then: the last never reached Metron
        assertEquals(
            listOf(
                "issue" to ApiRequestOutcome.SUCCEEDED,
                "arc" to ApiRequestOutcome.SUCCEEDED,
                "creator" to ApiRequestOutcome.RATE_LIMITED,
                "issue" to ApiRequestOutcome.HELD_BACK,
            ),
            counted,
        )
        assertEquals(3, requests.size)
    }

    @Test
    fun testServerErrorsAreCountedAsFailed() = runTest {
        // Given
        metron = { respondStatus(HttpStatusCode.BadGateway) }

        // When
        client().issue(1)

        // Then
        assertEquals(listOf("issue" to ApiRequestOutcome.FAILED), counted)
    }

    @Test
    fun testTheResourceIsThePathsFirstPart() {
        // Then
        assertEquals("issue", MetronClient.resourceOf(io.ktor.http.Url("https://metron.cloud/api/issue/12/")))
        assertEquals("series", MetronClient.resourceOf(io.ktor.http.Url("https://metron.cloud/api/series/?name=x")))
        assertEquals("api", MetronClient.resourceOf(io.ktor.http.Url("https://metron.cloud/api/")))
    }

    @Test
    fun testRateLimitHeadersMissingAPartAreIgnored() = runTest {
        // Given
        val client = client()

        // When: a limit with nothing left to compare it to, one with no limit, and the old pair without its reset
        listOf(
            mapOf("X-RateLimit-Burst-Limit" to "20"),
            mapOf("X-RateLimit-Burst-Remaining" to "0"),
            mapOf("X-RateLimit-Remaining" to "0"),
            mapOf("X-RateLimit-Remaining" to "5", "X-RateLimit-Reset" to "4102444800"),
        ).forEach { headers ->
            metron = { respondStatus(HttpStatusCode.NotFound, headers) }
            client.issue(1)
        }

        // Then: nothing to report, and no reason to wait
        assertEquals(emptyList(), client.reported())
        assertEquals(emptyList(), sleeps)

        // When: a window that doesn't say when it resets
        metron = { respondStatus(HttpStatusCode.NotFound, mapOf("X-RateLimit-Burst-Limit" to "20", "X-RateLimit-Burst-Remaining" to "0")) }
        client.issue(1)

        // Then
        assertNull(client.reported().single().resetsAtEpochMillis)
        assertEquals(emptyList(), sleeps)
    }
}
