package com.guturner.longbox.server.collecting.clients.metron.entities

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.server.Fixtures
import com.guturner.longbox.server.TestDatabase
import com.guturner.longbox.server.cachedBarcodes
import com.guturner.longbox.server.collecting.clients.metron.MetronClient
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.common.MetronConfig
import com.guturner.longbox.server.givenCatalogIssue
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
import java.time.Duration
import java.time.Instant
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * [CachedMetronCatalog] with its cache tables in a real, migrated Postgres and Metron on a
 * MockEngine. Skipped when Docker isn't running.
 */
class CachedMetronCatalogTest {

    private lateinit var db: Database

    private var now = Instant.parse("2026-12-04T12:00:00Z")

    /** Paths of every request sent to Metron, in order. */
    private val requests = mutableListOf<String>()
    /** Set to make Metron answer every request with this status. */
    private var metronStatus: HttpStatusCode? = null
    /** What the UPC search finds. */
    private var upcMatches: List<Long> = listOf(ISSUE_ID)

    @BeforeTest
    fun setUp() {
        db = TestDatabase.clean()
    }

    private fun catalog() = CachedMetronCatalog(
        db = db,
        metron = MetronClient(
            MetronConfig("guy", "s3cret", "Longbox/1.0 (test)", requestsPerMinute = 1_000, requestsPerDay = 1_000),
            MetronRateLimiter(perMinute = 1_000, perDay = 1_000),
            HttpClient(MockEngine { request -> requests += request.url.encodedPath; metron(request) }) {
                expectSuccess = false
                install(ContentNegotiation) { json(MetronClient.json) }
            },
        ),
        now = { now },
    )

    private fun MockRequestHandleScope.metron(request: HttpRequestData): HttpResponseData {
        metronStatus?.let { return respond("", it) }
        val path = request.url.encodedPath
        return when {
            path == "/api/issue/" ->
                ok("""{"count":${upcMatches.size},"next":null,"results":[${upcMatches.joinToString(",") { listItem(it) }}]}""")
            path == "/api/issue/$ISSUE_ID/" -> ok(ISSUE_JSON)
            path == "/api/creator/$CREATOR_ID/" -> ok("""{"id":$CREATOR_ID,"name":"Scott Snyder","birth":"1976-01-01"}""")
            path == "/api/arc/$ARC_ID/" -> ok("""{"id":$ARC_ID,"name":"The Zoo","desc":"Batman's first arc."}""")
            else -> respond("""{"detail":"Not found."}""", HttpStatusCode.NotFound, JSON_HEADERS)
        }
    }

    private fun MockRequestHandleScope.ok(json: String) = respond(json, HttpStatusCode.OK, JSON_HEADERS)

    private fun listItem(id: Long) = """{"id":$id,"number":"1","series":{"id":9000,"name":"Absolute Batman"}}"""

    private fun <T> Result<T>.successValue(): T = when (this) {
        is Result.Success -> value
        is Result.Failure -> fail("Expected success but got $error")
    }

    // ── Barcodes ─────────────────────────────────────────────────────────────

    @Test
    fun testFindByBarcodeLooksUpMetronOnceThenServesTheCache() = runTest {
        // Given
        val catalog = catalog()

        // When
        val first = catalog.findComicBookByBarcode(BARCODE)
        val second = catalog.findComicBookByBarcode(BARCODE)

        // Then
        assertEquals("Absolute Batman #1", first.successValue()?.displayTitle)
        assertEquals(ComicBookId(ISSUE_ID), second.successValue()?.id)
        assertEquals(listOf("/api/issue/", "/api/issue/$ISSUE_ID/"), requests)
        assertEquals(mapOf(BARCODE to ISSUE_ID), db.cachedBarcodes())
    }

    @Test
    fun testFindByBarcodeNotFoundIsCachedForTwelveHours() = runTest {
        // Given
        upcMatches = emptyList()
        val catalog = catalog()

        // When
        val first = catalog.findComicBookByBarcode(BARCODE)
        now = now.plus(Duration.ofHours(11))
        val withinTtl = catalog.findComicBookByBarcode(BARCODE)
        val requestsWithinTtl = requests.size
        now = now.plus(Duration.ofHours(2))
        catalog.findComicBookByBarcode(BARCODE)

        // Then
        assertEquals(Result.Success(null), first)
        assertEquals(Result.Success(null), withinTtl)
        assertEquals(1, requestsWithinTtl, "the cached miss answers without asking Metron")
        assertEquals(2, requests.size, "an expired miss asks Metron again")
        assertEquals(mapOf<String, Long?>(BARCODE to null), db.cachedBarcodes())
    }

    @Test
    fun testFindByBarcodeMetronDownReturnsTheFailureAndCachesNothing() = runTest {
        // Given
        metronStatus = HttpStatusCode.InternalServerError

        // When
        val result = catalog().findComicBookByBarcode(BARCODE)

        // Then
        assertIs<Result.Failure>(result)
        assertTrue(db.cachedBarcodes().isEmpty(), "a Metron outage mustn't be cached as 'not found'")
    }

    // ── Issues ───────────────────────────────────────────────────────────────

    @Test
    fun testFindByIdFreshCacheDoesNotAskMetron() = runTest {
        // Given — no store date, so the short 2-day TTL applies
        db.givenCatalogIssue(Fixtures.comicBook(id = ISSUE_ID), fetchedAt = now.minus(Duration.ofDays(1)))

        // When
        val result = catalog().findComicBookById(ComicBookId(ISSUE_ID))

        // Then
        assertEquals("Batman #1", result.successValue().displayTitle)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun testFindByIdStaleCacheIsRefreshedFromMetron() = runTest {
        // Given
        db.givenCatalogIssue(Fixtures.comicBook(id = ISSUE_ID), fetchedAt = now.minus(Duration.ofDays(3)))
        val catalog = catalog()

        // When
        val refreshed = catalog.findComicBookById(ComicBookId(ISSUE_ID))
        val cached = catalog.findComicBookById(ComicBookId(ISSUE_ID))

        // Then
        assertEquals("Absolute Batman #1", refreshed.successValue().displayTitle)
        assertEquals("Absolute Batman #1", cached.successValue().displayTitle)
        assertEquals(listOf("/api/issue/$ISSUE_ID/"), requests, "the refreshed copy was stored")
    }

    @Test
    fun testFindByIdStaleCacheIsServedWhenMetronIsDown() = runTest {
        // Given
        db.givenCatalogIssue(Fixtures.comicBook(id = ISSUE_ID), fetchedAt = now.minus(Duration.ofDays(3)))
        metronStatus = HttpStatusCode.ServiceUnavailable

        // When
        val result = catalog().findComicBookById(ComicBookId(ISSUE_ID))

        // Then
        assertEquals("Batman #1", result.successValue().displayTitle)
    }

    @Test
    fun testFindByIdUnknownIssueIsNotFound() = runTest {
        // When
        val result = catalog().findComicBookById(ComicBookId(404))

        // Then
        assertEquals(Result.Failure(ApplicationError.NotFound), result)
    }

    @Test
    fun testFindByIdMetronDownWithNothingCachedFails() = runTest {
        // Given
        metronStatus = HttpStatusCode.InternalServerError

        // When
        val result = catalog().findComicBookById(ComicBookId(ISSUE_ID))

        // Then
        assertIs<Result.Failure>(result)
    }

    // ── Creators and story arcs ──────────────────────────────────────────────

    @Test
    fun testFindCreatorIsCachedForThirtyDays() = runTest {
        // Given
        val catalog = catalog()

        // When
        val first = catalog.findComicBookCreatorById(ComicBookCreatorId(CREATOR_ID))
        now = now.plus(Duration.ofDays(29))
        catalog.findComicBookCreatorById(ComicBookCreatorId(CREATOR_ID))
        val requestsWithinTtl = requests.size
        now = now.plus(Duration.ofDays(2))
        catalog.findComicBookCreatorById(ComicBookCreatorId(CREATOR_ID))

        // Then
        assertEquals("Scott Snyder", first.successValue().name)
        assertEquals(1, requestsWithinTtl)
        assertEquals(2, requests.size)
    }

    @Test
    fun testFindCreatorStaleCacheIsServedWhenMetronIsDown() = runTest {
        // Given
        catalog().findComicBookCreatorById(ComicBookCreatorId(CREATOR_ID))
        now = now.plus(Duration.ofDays(31))
        metronStatus = HttpStatusCode.ServiceUnavailable

        // When
        val result = catalog().findComicBookCreatorById(ComicBookCreatorId(CREATOR_ID))

        // Then
        assertEquals("Scott Snyder", result.successValue().name)
    }

    @Test
    fun testFindCreatorUnknownIsNotFound() = runTest {
        // When
        val result = catalog().findComicBookCreatorById(ComicBookCreatorId(404))

        // Then
        assertEquals(Result.Failure(ApplicationError.NotFound), result)
    }

    @Test
    fun testFindStoryArcIsFetchedThenCached() = runTest {
        // Given
        val catalog = catalog()

        // When
        val first = catalog.findStoryArcById(StoryArcId(ARC_ID))
        val second = catalog.findStoryArcById(StoryArcId(ARC_ID))

        // Then
        assertEquals("The Zoo", first.successValue().name)
        assertEquals("The Zoo", second.successValue().name)
        assertEquals(listOf("/api/arc/$ARC_ID/"), requests)
    }

    private companion object {
        const val BARCODE = "76194138548000111"
        const val ISSUE_ID = 140_000L
        const val CREATOR_ID = 10L
        const val ARC_ID = 77L
        val JSON_HEADERS = headersOf(HttpHeaders.ContentType, "application/json")

        /** Released in 2024, so the long 30-day issue TTL applies. */
        val ISSUE_JSON = """
            {"id":$ISSUE_ID,"publisher":{"id":2,"name":"DC Comics"},
             "series":{"id":9000,"name":"Absolute Batman","sort_name":"Absolute Batman","volume":1,"year_began":2024},
             "number":"1","name":["The Zoo, Part One"],"store_date":"2024-10-09","upc":"$BARCODE",
             "credits":[{"id":$CREATOR_ID,"creator":"Scott Snyder","role":[{"id":1,"name":"Writer"}]}]}
        """.trimIndent()
    }
}
