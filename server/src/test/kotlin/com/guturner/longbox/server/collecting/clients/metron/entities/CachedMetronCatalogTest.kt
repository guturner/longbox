package com.guturner.longbox.server.collecting.clients.metron.entities

import com.guturner.longbox.domain.collecting.entities.CharacterRef
import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.collecting.entities.IssueDetails
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.CharacterId
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.pulling.constants.NEW_RELEASE_PUBLISHERS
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
import io.ktor.http.Parameters
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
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

    /** Query parameters of every request sent to Metron, in order. */
    private val requestParameters = mutableListOf<Parameters>()

    /** Set to make Metron answer every request with this status. */
    private var metronStatus: HttpStatusCode? = null

    /** Paths Metron fails, while the rest answer. */
    private val failingPaths = mutableSetOf<String>()

    /** What the UPC search finds. */
    private var upcMatches: List<Long> = listOf(ISSUE_ID)

    /** The ComicVine id Metron records for the issue and the arc (FEAT-45). */
    private var cvId: Long? = 1137136

    @BeforeTest
    fun setUp() {
        db = TestDatabase.clean()
    }

    private fun catalog() = CachedMetronCatalog(
        db = db,
        metron = MetronClient(
            MetronConfig("guy", "s3cret", "Longbox/1.0 (test)", requestsPerMinute = 1_000, requestsPerDay = 1_000),
            MetronRateLimiter(perMinute = 1_000, perDay = 1_000),
            HttpClient(
                MockEngine { request ->
                    requests += request.url.encodedPath
                    requestParameters += request.url.parameters
                    metron(request)
                },
            ) {
                expectSuccess = false
                install(ContentNegotiation) { json(MetronClient.json) }
            },
        ),
        now = { now },
    )

    private fun MockRequestHandleScope.metron(request: HttpRequestData): HttpResponseData {
        metronStatus?.let { return respond("", it) }
        val path = request.url.encodedPath
        if (path in failingPaths) return respond("", HttpStatusCode.InternalServerError)
        return when {
            path == "/api/issue/" ->
                ok("""{"count":${upcMatches.size},"next":null,"results":[${upcMatches.joinToString(",") { listItem(it) }}]}""")

            path == "/api/issue/$ISSUE_ID/" -> ok(ISSUE_JSON.replaceFirst("{", "{\"cv_id\":$cvId,"))

            path == "/api/creator/$CREATOR_ID/" -> ok("""{"id":$CREATOR_ID,"name":"Scott Snyder","birth":"1976-01-01"}""")

            path == "/api/arc/$ARC_ID/" -> ok("""{"id":$ARC_ID,"name":"The Zoo","desc":"Batman's first arc.","cv_id":$cvId}""")

            path == "/api/publisher/" -> ok(PUBLISHERS_JSON)

            path == "/api/arc/" -> ok(ARCS_JSON)

            path == "/api/series/" -> ok(SERIES_JSON)

            else -> respond("""{"detail":"Not found."}""", HttpStatusCode.NotFound, JSON_HEADERS)
        }
    }

    private fun MockRequestHandleScope.ok(json: String) = respond(json, HttpStatusCode.OK, JSON_HEADERS)

    private fun listItem(id: Long) = """{"id":$id,"number":"1","series":{"id":9000,"name":"Absolute Batman"}}"""

    private fun <T> Result<T>.successValue(): T = when (this) {
        is Result.Success -> value
        is Result.Failure -> fail("Expected success but got $error")
    }

    @Test
    fun testFindByBarcodeLooksUpMetronOnceThenServesTheCache() = runTest {
        // Given
        val catalog = catalog()

        // When
        val first = catalog.findComicBookByBarcode(BARCODE)
        val second = catalog.findComicBookByBarcode(BARCODE)

        // Then
        assertEquals("Absolute Batman (2024) #1", first.successValue()?.displayTitle)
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
    fun testFindByBarcodeWithAPeriodicalAddOnOnOneIssueIsFound() = runTest {
        // Given: a 1970s-80s newsstand code, 12 digits and the 2-digit month (FIX-101), that Metron lists once
        val catalog = catalog()

        // When
        val found = catalog.findComicBookByBarcode(PERIODICAL_BARCODE)

        // Then
        assertEquals(ComicBookId(ISSUE_ID), found.successValue()?.id)
        assertEquals(mapOf(PERIODICAL_BARCODE to ISSUE_ID), db.cachedBarcodes())
    }

    @Test
    fun testFindByBarcodeWithAPeriodicalAddOnOnSeveralIssuesIsLeftUnmatched() = runTest {
        // Given: the month's code repeats every year, so Metron lists it on February 1982 and February 1983 both
        upcMatches = listOf(ISSUE_ID, ISSUE_ID + 12)
        val catalog = catalog()

        // When
        val found = catalog.findComicBookByBarcode(PERIODICAL_BARCODE)

        // Then: not filed as whichever came first; it's left to link by hand
        assertEquals(Result.Success(null), found)
        assertEquals(listOf("/api/issue/"), requests)
        assertEquals(mapOf<String, Long?>(PERIODICAL_BARCODE to null), db.cachedBarcodes())
    }

    @Test
    fun testFindByBarcodeWithASupplementOnSeveralIssuesTakesTheFirst() = runTest {
        // Given: a duplicate listing of a 17-digit code, which names one issue
        upcMatches = listOf(ISSUE_ID, ISSUE_ID + 1)

        // When
        val found = catalog().findComicBookByBarcode(BARCODE)

        // Then: as before FIX-101
        assertEquals(ComicBookId(ISSUE_ID), found.successValue()?.id)
    }

    @Test
    fun testSearchIssuesByBarcodeListsEachIssueInEveryForm() = runTest {
        // Given: Metron answers every UPC search with the issue (FIX-101)
        val catalog = catalog()

        // When: a newsstand code, tried as scanned and as printed
        val found = catalog.searchIssuesByBarcode(PERIODICAL_BARCODE)

        // Then: one issue however often it's listed, looked up in full once
        assertEquals(listOf(ComicBookId(ISSUE_ID)), found.successValue().map { it.id })
        assertEquals(listOf("07148602498902", "0714860249802"), requestParameters.filter { it.contains("upc") }.map { it["upc"] })
        assertEquals(1, requests.count { it == "/api/issue/$ISSUE_ID/" })
    }

    @Test
    fun testSearchIssuesByBarcodeThatDoesNotParseFindsNothing() = runTest {
        // When
        val found = catalog().searchIssuesByBarcode("12345")

        // Then
        assertEquals(emptyList(), found.successValue())
        assertTrue(requests.isEmpty())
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

    @Test
    fun testFindByIdFreshCacheDoesNotAskMetron() = runTest {
        // Given — no store date, so the short 2-day TTL applies
        db.givenCatalogIssue(Fixtures.comicBook(id = ISSUE_ID), fetchedAt = now.minus(Duration.ofDays(1)))

        // When
        val result = catalog().findComicBookById(ComicBookId(ISSUE_ID))

        // Then
        assertEquals("Batman (2024) #1", result.successValue().displayTitle)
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
        assertEquals("Absolute Batman (2024) #1", refreshed.successValue().displayTitle)
        assertEquals("Absolute Batman (2024) #1", cached.successValue().displayTitle)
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
        assertEquals("Batman (2024) #1", result.successValue().displayTitle)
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

    @Test
    fun testFindReleasesAsksMetronOncePerRequestedPublisher() = runTest {
        // Given
        val catalog = catalog()

        // When
        val result = catalog.findComicBookReleasesInRange(FROM, TO, setOf("Image", "Boom! Studios"))

        // Then
        assertEquals(listOf<String?>("Image", "Boom! Studios"), requestParameters.map { it["publisher_name"] })
        assertEquals(listOf<String?>("2024-10-02", "2024-10-02"), requestParameters.map { it["store_date_range_after"] })
        val comics = result.successValue()
        assertEquals(listOf(ComicBookId(ISSUE_ID)), comics.map { it.id }) // the same issue twice is reported once
        assertEquals("Image", comics.single().publisher.name)
    }

    @Test
    fun testFindReleasesWithoutPublishersFetchesEveryNewReleasePublisher() = runTest {
        // Given
        val catalog = catalog()

        // When
        catalog.findComicBookReleasesInRange(FROM, TO).successValue()

        // Then
        assertEquals(NEW_RELEASE_PUBLISHERS.toList<String?>(), requestParameters.map { it["publisher_name"] })
    }

    @Test
    fun testFindReleasesCachesEachPublisherSeparately() = runTest {
        // Given
        val catalog = catalog()
        catalog.findComicBookReleasesInRange(FROM, TO, setOf("Image"))
        requestParameters.clear()

        // When
        catalog.findComicBookReleasesInRange(FROM, TO, setOf("Image", "Oni Press"))

        // Then: only the publisher not seen yet goes to Metron
        assertEquals(listOf<String?>("Oni Press"), requestParameters.map { it["publisher_name"] })
    }

    @Test
    fun testFindReleasesRefreshesAfterSixHours() = runTest {
        // Given
        val catalog = catalog()
        catalog.findComicBookReleasesInRange(FROM, TO, setOf("Image"))
        now = now.plus(Duration.ofHours(7))

        // When
        catalog.findComicBookReleasesInRange(FROM, TO, setOf("Image"))

        // Then
        assertEquals(2, requests.size)
    }

    @Test
    fun testFindReleasesMetronDownFails() = runTest {
        // Given
        metronStatus = HttpStatusCode.InternalServerError

        // When
        val result = catalog().findComicBookReleasesInRange(FROM, TO, setOf("Image"))

        // Then
        assertIs<Result.Failure>(result)
    }

    @Test
    fun testSearchPublishersSortsByNameAndCachesCaseInsensitively() = runTest {
        // Given
        val catalog = catalog()

        // When
        val first = catalog.searchPublishers(" Image ")
        val second = catalog.searchPublishers("image")

        // Then
        assertEquals(listOf("Image", "Image Comics (UK)"), first.successValue().map { it.name })
        assertEquals(PublisherId(7), first.successValue().first().id)
        assertEquals(first, second)
        assertEquals(listOf("/api/publisher/"), requests)
        assertEquals("Image", requestParameters.single()["name"])
    }

    @Test
    fun testSearchStoryArcsSortsByNameAndCaches() = runTest {
        // Given
        val catalog = catalog()

        // When
        val first = catalog.searchStoryArcs(" Knight ")
        val second = catalog.searchStoryArcs("KNIGHT")

        // Then
        assertEquals(listOf(StoryArcRef(StoryArcId(42), "Knightfall"), StoryArcRef(StoryArcId(43), "Knightquest")), first.successValue())
        assertEquals(first, second)
        assertEquals(listOf("/api/arc/"), requests)
        assertEquals("Knight", requestParameters.single()["name"])
    }

    @Test
    fun testSearchStoryArcsIgnoresQueriesShorterThanTwoCharacters() = runTest {
        // When
        val result = catalog().searchStoryArcs("k")

        // Then
        assertEquals(emptyList<StoryArcRef>(), result.successValue())
        assertTrue(requests.isEmpty())
    }

    @Test
    fun testSearchPublishersIgnoresQueriesShorterThanTwoCharacters() = runTest {
        // When
        val result = catalog().searchPublishers(" i ")

        // Then
        assertEquals(emptyList<ComicBookPublisher>(), result.successValue())
        assertTrue(requests.isEmpty())
    }

    @Test
    fun testSearchSeriesMapsResultsAndDropsOnesWithoutAPublisher() = runTest {
        // When
        val result = catalog().searchSeries("saga")

        // Then
        val series = result.successValue()
        assertEquals(listOf(ComicBookSeriesId(500)), series.map { it.id })
        assertEquals("Saga (2012)", series.single().displayName)
        assertEquals("Image", series.single().publisher.name)
        assertEquals(2012, series.single().yearBegan)
        assertEquals(72, series.single().issueCount)
        assertEquals("saga", requestParameters.single()["name"])
        assertEquals(null, requestParameters.single()["publisher_id"])
    }

    @Test
    fun testSearchSeriesWithinAPublisherCanBrowseWithoutAQuery() = runTest {
        // Given
        val catalog = catalog()

        // When
        catalog.searchSeries("", PublisherId(7)).successValue()
        catalog.searchSeries("  ", PublisherId(7)).successValue()

        // Then: one request, filtered by publisher, with no name
        val parameters = requestParameters.single()
        assertEquals("7", parameters["publisher_id"])
        assertEquals(null, parameters["name"])
    }

    @Test
    fun testSearchSeriesWithoutAPublisherNeedsAQuery() = runTest {
        // When
        val result = catalog().searchSeries("s")

        // Then
        assertEquals(emptyList<ComicBookSeriesSummary>(), result.successValue())
        assertTrue(requests.isEmpty())
    }

    @Test
    fun testSearchIssuesFindsTheSeriesIssueAndCachesIt() = runTest {
        // Given: Metron also lists an issue it then can't fetch
        upcMatches = listOf(ISSUE_ID, 404_404)

        // When
        val result = catalog().searchIssues(ComicBookSeriesId(9000), " #1 ")

        // Then
        assertEquals(listOf(ComicBookId(ISSUE_ID)), result.successValue().map { it.id })
        assertEquals(
            mapOf("series_id" to "9000", "number" to "1"),
            requestParameters.first().let { p ->
                p.names().filter { it != "page" }.associateWith { p[it]!! }
            },
        )
        val cachedRequests = requests.size
        catalog().findComicBookById(ComicBookId(ISSUE_ID))
        assertEquals(cachedRequests, requests.size, "the issue is cached for the link")
    }

    @Test
    fun testSearchIssuesWithoutANumberDoesNotAskMetron() = runTest {
        // When
        val result = catalog().searchIssues(ComicBookSeriesId(9000), " # ")

        // Then
        assertEquals(Result.Success(emptyList()), result)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun testSearchIssuesMetronDownFails() = runTest {
        // Given
        metronStatus = HttpStatusCode.InternalServerError

        // When
        val result = catalog().searchIssues(ComicBookSeriesId(9000), "1")

        // Then
        assertIs<Result.Failure>(result)
    }

    @Test
    fun testSearchFailuresAreNotCached() = runTest {
        // Given
        val catalog = catalog()
        metronStatus = HttpStatusCode.InternalServerError
        assertIs<Result.Failure>(catalog.searchSeries("saga"))
        metronStatus = null

        // When
        val result = catalog.searchSeries("saga")

        // Then
        assertEquals(1, result.successValue().size)
        assertEquals(2, requests.size)
    }

    @Test
    fun testSearchResultsExpireAfterTwelveHours() = runTest {
        // Given
        val catalog = catalog()
        catalog.searchPublishers("image")
        now = now.plus(Duration.ofHours(13))

        // When
        catalog.searchPublishers("image")

        // Then
        assertEquals(2, requests.size)
    }

    @Test
    fun testSearchCacheIsClearedOnceItIsFull() = runTest {
        // Given
        val catalog = catalog()
        repeat(500) { catalog.searchPublishers("query $it") }
        requests.clear()

        // When: the 501st query evicts everything, so an early query has to be fetched again
        catalog.searchPublishers("query 500")
        catalog.searchPublishers("query 0")

        // Then
        assertEquals(2, requests.size)
    }

    @Test
    fun testFetchingAnIssueRecordsItsComicVineId() = runTest {
        // Given
        val catalog = catalog()
        catalog.findComicBookById(ComicBookId(ISSUE_ID))

        // When
        val cvIssue = catalog.findComicBookIdIn(ComicBookId(ISSUE_ID), IntegrationId.COMICVINE)

        // Then: read from the cache, not asked again
        assertEquals(Result.Success(1137136L), cvIssue)
        assertEquals(listOf("/api/issue/$ISSUE_ID/"), requests)
    }

    @Test
    fun testAnIssueCachedBeforeFeat45IsFetchedForItsComicVineIdOnce() = runTest {
        // Given: cached before Metron's ComicVine ids were recorded
        db.givenCatalogIssue(Fixtures.comicBook(id = ISSUE_ID), fetchedAt = now)
        val catalog = catalog()

        // When
        val first = catalog.findComicBookIdIn(ComicBookId(ISSUE_ID), IntegrationId.COMICVINE)
        val second = catalog.findComicBookIdIn(ComicBookId(ISSUE_ID), IntegrationId.COMICVINE)

        // Then
        assertEquals(Result.Success(1137136L), first)
        assertEquals(first, second)
        assertEquals(1, requests.size)
    }

    @Test
    fun testAnIssueWithoutAComicVineIdIsRememberedAsNone() = runTest {
        // Given
        cvId = null
        val catalog = catalog()

        // When
        val first = catalog.findComicBookIdIn(ComicBookId(ISSUE_ID), IntegrationId.COMICVINE)
        val second = catalog.findComicBookIdIn(ComicBookId(ISSUE_ID), IntegrationId.COMICVINE)

        // Then
        assertEquals(Result.Success(null), first)
        assertEquals(Result.Success(null), second)
        assertEquals(1, requests.size)
    }

    @Test
    fun testCrossReferencesToOtherCatalogs() = runTest {
        // Given
        val catalog = catalog()

        // When / Then: Metron's own id is itself; catalogs Metron doesn't record are unknown
        assertEquals(Result.Success(ISSUE_ID), catalog.findComicBookIdIn(ComicBookId(ISSUE_ID), IntegrationId.METRON))
        assertEquals(Result.Success(null), catalog.findComicBookIdIn(ComicBookId(ISSUE_ID), IntegrationId.EBAY))
        assertEquals(Result.Success(null), catalog.findComicBookIdIn(ComicBookId(404), IntegrationId.COMICVINE))
        assertTrue(requests.all { it == "/api/issue/404/" })
    }

    @Test
    fun testACrossReferenceFailsWhenMetronDoes() = runTest {
        // Given
        metronStatus = HttpStatusCode.InternalServerError
        val catalog = catalog()

        // When / Then
        assertIs<Result.Failure>(catalog.findComicBookIdIn(ComicBookId(ISSUE_ID), IntegrationId.COMICVINE))
        assertIs<Result.Failure>(catalog.findStoryArcIdIn(StoryArcId(ARC_ID), IntegrationId.COMICVINE))
    }

    @Test
    fun testAnArcsComicVineIdFromAnEarlierLookup() = runTest {
        // Given
        val catalog = catalog()
        catalog.findStoryArcById(StoryArcId(ARC_ID))

        // When
        val match = catalog.findStoryArcIdIn(StoryArcId(ARC_ID), IntegrationId.COMICVINE)

        // Then
        assertEquals(Result.Success(StoryArcId(1137136, IntegrationId.COMICVINE)), match)
        assertEquals(listOf("/api/arc/$ARC_ID/"), requests)
    }

    @Test
    fun testAnArcNotSeenYetIsFetchedAndKept() = runTest {
        // Given
        val catalog = catalog()

        // When
        val match = catalog.findStoryArcIdIn(StoryArcId(ARC_ID), IntegrationId.COMICVINE)
        val arc = catalog.findStoryArcById(StoryArcId(ARC_ID))

        // Then: one request, and the arc itself is cached too
        assertEquals(Result.Success(StoryArcId(1137136, IntegrationId.COMICVINE)), match)
        assertEquals("The Zoo", arc.successValue().name)
        assertEquals(1, requests.size)
    }

    @Test
    fun testArcCrossReferencesThatCantBe() = runTest {
        // Given
        val catalog = catalog()
        val comicVineArc = StoryArcId(5, IntegrationId.COMICVINE)

        // When / Then
        assertEquals(Result.Success(comicVineArc), catalog.findStoryArcIdIn(comicVineArc, IntegrationId.COMICVINE))
        assertEquals(Result.Success(null), catalog.findStoryArcIdIn(comicVineArc, IntegrationId.METRON))
        assertEquals(Result.Success(null), catalog.findStoryArcIdIn(StoryArcId(ARC_ID), IntegrationId.EBAY))
        assertEquals(Result.Success(null), catalog.findStoryArcIdIn(StoryArcId(404), IntegrationId.COMICVINE))
        cvId = null
        assertEquals(Result.Success(null), catalog.findStoryArcIdIn(StoryArcId(ARC_ID), IntegrationId.COMICVINE))
    }

    @Test
    fun testAnotherCatalogsArcIsNotMetrons() = runTest {
        // When / Then
        assertEquals(Result.Failure(ApplicationError.NotFound), catalog().findStoryArcById(StoryArcId(ARC_ID, IntegrationId.COMICVINE)))
        assertTrue(requests.isEmpty())
    }

    @Test
    fun testMetronsDetailsAreItsIssuesOwn() = runTest {
        // Given
        val arc = StoryArcRef(StoryArcId(ARC_ID), "The Zoo")
        val comic = Fixtures.comicBook(id = ISSUE_ID).copy(summary = "Batman begins.", storyArcs = listOf(arc), characters = listOf(batman))
        val catalog = catalog()

        // When / Then
        assertEquals(IntegrationId.METRON, catalog.source)
        assertEquals(mapOf(comic.id to IssueDetails("Batman begins.", listOf(arc), listOf(batman))), catalog.cachedIssueDetails(listOf(comic)))
        assertEquals(Result.Success(IssueDetails("Batman begins.", listOf(arc), listOf(batman))), catalog.findIssueDetails(comic))
        assertTrue(requests.isEmpty())
    }

    private val batman = CharacterRef(CharacterId(1), "Batman")
    private val alfred = CharacterRef(CharacterId(2), "Alfred Pennyworth")

    @Test
    fun testAnIssuesCharactersComeWithIt() = runTest {
        // When (FEAT-49)
        val comic = (catalog().findComicBookById(ComicBookId(ISSUE_ID)) as Result.Success).value

        // Then: A to Z
        assertEquals(listOf(alfred, batman), comic.characters)
    }

    @Test
    fun testAnIssueCachedBeforeCharactersIsFetchedAgainForThem() = runTest {
        // Given: cached before FEAT-49, so its record has no characters
        val catalog = catalog()
        val cachedBefore = (catalog.findComicBookById(ComicBookId(ISSUE_ID)) as Result.Success).value.copy(characters = null)
        requests.clear()

        // When
        val details = catalog.findIssueDetails(cachedBefore)

        // Then: fetched once, and saved, so the library has them from then on
        assertEquals(listOf(alfred, batman), (details as Result.Success).value.characters)
        assertEquals(listOf("/api/issue/$ISSUE_ID/"), requests)
        assertEquals(listOf(alfred, batman), (catalog.findComicBookById(ComicBookId(ISSUE_ID)) as Result.Success).value.characters)
    }

    @Test
    fun testARateLimitWhileFetchingCharactersIsPassedOn() = runTest {
        // Given
        val cachedBefore = Fixtures.comicBook(id = ISSUE_ID).copy(summary = "Batman begins.")
        metronStatus = HttpStatusCode.TooManyRequests

        // When
        val details = catalog().findIssueDetails(cachedBefore)

        // Then: so a background refresh stops asking until its next pass
        assertIs<ApplicationError.RateLimited>((details as Result.Failure).error)
    }

    @Test
    fun testOtherFailuresWhileFetchingCharactersKeepWhatsCached() = runTest {
        // Given
        val cachedBefore = Fixtures.comicBook(id = ISSUE_ID).copy(summary = "Batman begins.")
        metronStatus = HttpStatusCode.BadGateway

        // When
        val details = catalog().findIssueDetails(cachedBefore)

        // Then: the summary still shows; the characters are still owed
        assertEquals(Result.Success(IssueDetails("Batman begins.", emptyList(), null)), details)
    }

    private companion object {
        const val BARCODE = "76194138548000111"

        /** Conan the Barbarian #131 (Feb 1982): 071486024989 02. */
        const val PERIODICAL_BARCODE = "07148602498902"
        const val ISSUE_ID = 140_000L
        const val CREATOR_ID = 10L
        const val ARC_ID = 77L
        val JSON_HEADERS = headersOf(HttpHeaders.ContentType, "application/json")
        val FROM = CalendarDate(2024, 10, 2)
        val TO = CalendarDate(2024, 10, 8)

        val ARCS_JSON = """
            {"count":2,"next":null,"results":[
             {"id":43,"name":"Knightquest","modified":"2024-01-01T00:00:00Z"},
             {"id":42,"name":"Knightfall","modified":"2024-01-01T00:00:00Z"}]}
        """.trimIndent()

        val PUBLISHERS_JSON = """
            {"count":2,"next":null,"results":[
             {"id":8,"name":"Image Comics (UK)","modified":"2024-01-01T00:00:00Z"},
             {"id":7,"name":"Image","modified":"2024-01-01T00:00:00Z"}]}
        """.trimIndent()

        val SERIES_JSON = """
            {"count":2,"next":null,"results":[
             {"id":500,"series":"Saga (2012)","year_began":2012,"issue_count":72,"publisher":{"id":7,"name":"Image"}},
             {"id":501,"series":"Saga Companion (2024)"}]}
        """.trimIndent()

        /** Released in 2024, so the long 30-day issue TTL applies. */
        val ISSUE_JSON = """
            {"id":$ISSUE_ID,"publisher":{"id":2,"name":"DC Comics"},
             "series":{"id":9000,"name":"Absolute Batman","sort_name":"Absolute Batman","volume":1,"year_began":2024},
             "number":"1","name":["The Zoo, Part One"],"store_date":"2024-10-09","upc":"$BARCODE",
             "credits":[{"id":$CREATOR_ID,"creator":"Scott Snyder","role":[{"id":1,"name":"Writer"}]}],
             "characters":[{"id":1,"name":"Batman","modified":"2024-10-01T12:00:00-04:00"},
                           {"id":2,"name":"Alfred Pennyworth","modified":"2024-10-01T12:00:00-04:00"}]}
        """.trimIndent()
    }

    @Test
    fun testALookupMetronFailsHalfwayThroughFailsAndRemembersNothing() = runTest {
        // Given: the barcode is found, but not the issue it's on
        failingPaths += "/api/issue/$ISSUE_ID/"
        val catalog = catalog()

        // When / Then
        assertIs<Result.Failure>(catalog.findComicBookByBarcode(BARCODE))
        assertIs<Result.Failure>(catalog.searchIssuesByBarcode("07148602498902"))
        assertIs<Result.Failure>(catalog.searchIssues(ComicBookSeriesId(9_000), "1"))
        assertEquals(emptyMap(), db.cachedBarcodes(), "A failure isn't a miss, so the next scan asks again")

        // When / Then
        failingPaths += "/api/issue/"
        assertIs<Result.Failure>(catalog.searchIssuesByBarcode("07148602498902"))

        // When / Then: well again
        failingPaths.clear()
        assertEquals(ComicBookId(ISSUE_ID), catalog.findComicBookByBarcode(BARCODE).successValue()?.id)
    }
}
