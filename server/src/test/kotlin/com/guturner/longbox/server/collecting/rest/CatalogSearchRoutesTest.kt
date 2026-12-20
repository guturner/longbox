package com.guturner.longbox.server.collecting.rest

import com.guturner.longbox.contract.collecting.dtos.ComicBookSeriesSummaryDto
import com.guturner.longbox.contract.collecting.dtos.IssueSearchResponse
import com.guturner.longbox.contract.collecting.dtos.PublisherSearchResponse
import com.guturner.longbox.contract.collecting.dtos.SeriesSearchResponse
import com.guturner.longbox.contract.collecting.dtos.StoryArcSearchResponse
import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.common.ApplicationErrorDto
import com.guturner.longbox.contract.crediting.dtos.ComicBookPublisherDto
import com.guturner.longbox.contract.sorting.dtos.StoryArcRefDto
import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.collecting.usecases.SearchStoryArcsUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.server.Fixtures
import com.guturner.longbox.server.MockComicBookCatalogSearchRepository
import com.guturner.longbox.server.StoryArcCatalogOf
import com.guturner.longbox.server.TestSessions
import com.guturner.longbox.server.jsonClient
import com.guturner.longbox.server.longboxApi
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CatalogSearchRoutesTest {

    private val sessions = TestSessions()
    private val image = ComicBookPublisher(PublisherId(7), "Image")
    private val marvel = ComicBookPublisher(PublisherId(1), "Marvel")
    private val search = MockComicBookCatalogSearchRepository().apply {
        publishers += listOf(image, marvel)
        series += ComicBookSeriesSummary(ComicBookSeriesId(500), "Saga (2012)", image, yearBegan = 2012, issueCount = 72)
        series += ComicBookSeriesSummary(ComicBookSeriesId(600), "Savage Avengers (2019)", marvel)
        storyArcs += StoryArcRef(StoryArcId(42), "Knightfall")
        issues[ComicBookSeriesId(500) to "1"] = listOf(Fixtures.comicBook(140_000))
        issuesByBarcode["07148602498908"] = listOf(Fixtures.comicBook(16_459), Fixtures.comicBook(8_565))
    }

    private fun ApplicationTestBuilder.api() = longboxApi(sessions.tokens) {
        catalogSearchRoutes(search, SearchStoryArcsUseCase(listOf(StoryArcCatalogOf(search = search))))
    }

    private suspend fun ApplicationTestBuilder.signedIn(): HttpClient = jsonClient(sessions.signIn().tokens.accessToken)

    @Test
    fun testSearchRequiresSignIn() = testApplication {
        // Given
        api()

        // When
        val response = jsonClient().get("$API_V1/catalog/publishers?q=image")

        // Then
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertTrue(search.publisherQueries.isEmpty())
    }

    @Test
    fun testSearchPublishers() = testApplication {
        // Given
        api()

        // When
        val response = signedIn().get("$API_V1/catalog/publishers?q=%20imag%20")

        // Then
        assertEquals(PublisherSearchResponse(listOf(ComicBookPublisherDto(7, "Image"))), response.body<PublisherSearchResponse>())
        assertEquals(listOf("imag"), search.publisherQueries)
    }

    @Test
    fun testSearchStoryArcs() = testApplication {
        // Given
        api()

        // When
        val response = signedIn().get("$API_V1/catalog/arcs?q=%20knight%20")

        // Then
        assertEquals(StoryArcSearchResponse(listOf(StoryArcRefDto(42, "Knightfall"))), response.body<StoryArcSearchResponse>())
        assertEquals(listOf("knight"), search.storyArcQueries)
    }

    @Test
    fun testATooLongArcSearchIsRefused() = testApplication {
        // Given
        api()

        // When
        val response = signedIn().get("$API_V1/catalog/arcs?q=" + "a".repeat(101))

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue(search.storyArcQueries.isEmpty())
    }

    @Test
    fun testSearchIssuesInASeries() = testApplication {
        // Given
        api()

        // When
        val response = signedIn().get("$API_V1/catalog/issues?seriesId=500&number=%201%20")

        // Then
        assertEquals(listOf(140_000L), response.body<IssueSearchResponse>().issues.map { it.id })
        assertEquals(listOf(ComicBookSeriesId(500) to "1"), search.issueQueries)
    }

    @Test
    fun testSearchIssuesByBarcode() = testApplication {
        // Given
        api()

        // When: a newsstand code, every year's August Conan (FIX-101)
        val response = signedIn().get("$API_V1/catalog/issues?barcode=07148602498908")

        // Then
        assertEquals(listOf(16_459L, 8_565L), response.body<IssueSearchResponse>().issues.map { it.id })
        assertEquals(listOf("07148602498908"), search.barcodeQueries)
    }

    @Test
    fun testBadBarcodeSearchesNeverReachTheCatalog() = testApplication {
        // Given
        api()
        val client = signedIn()

        // When
        val letters = client.get("$API_V1/catalog/issues?barcode=0714860249x908")
        val long = client.get("$API_V1/catalog/issues?barcode=${"7".repeat(18)}")

        // Then
        assertEquals(listOf(HttpStatusCode.BadRequest, HttpStatusCode.BadRequest), listOf(letters.status, long.status))
        assertTrue(search.barcodeQueries.isEmpty())
    }

    @Test
    fun testBadIssueSearchesNeverReachTheCatalog() = testApplication {
        // Given
        api()
        val client = signedIn()

        // When
        val noSeries = client.get("$API_V1/catalog/issues?number=1")
        val badSeries = client.get("$API_V1/catalog/issues?seriesId=saga&number=1")
        val longNumber = client.get("$API_V1/catalog/issues?seriesId=500&number=${"9".repeat(26)}")

        // Then
        assertEquals(
            listOf(HttpStatusCode.BadRequest, HttpStatusCode.BadRequest, HttpStatusCode.BadRequest),
            listOf(noSeries.status, badSeries.status, longNumber.status),
        )
        assertTrue(search.issueQueries.isEmpty())
    }

    @Test
    fun testSearchSeriesAcrossPublishers() = testApplication {
        // Given
        api()

        // When
        val response = signedIn().get("$API_V1/catalog/series?q=sa")

        // Then
        assertEquals(listOf(500L, 600L), response.body<SeriesSearchResponse>().series.map { it.id })
        assertEquals(listOf<Pair<String, PublisherId?>>("sa" to null), search.seriesQueries)
    }

    @Test
    fun testSearchSeriesWithinAPublisher() = testApplication {
        // Given
        api()

        // When
        val response = signedIn().get("$API_V1/catalog/series?publisherId=7")

        // Then
        assertEquals(
            listOf(ComicBookSeriesSummaryDto(500, "Saga (2012)", ComicBookPublisherDto(7, "Image"), 2012, 72)),
            response.body<SeriesSearchResponse>().series,
        )
        assertEquals(listOf<Pair<String, PublisherId?>>("" to PublisherId(7)), search.seriesQueries)
    }

    @Test
    fun testBadSearchesNeverReachTheCatalog() = testApplication {
        // Given
        api()
        val client = signedIn()
        val overlong = "x".repeat(MAX_SEARCH_QUERY_LENGTH + 1)

        // When / Then
        for (path in listOf("publishers?q=$overlong", "series?q=$overlong", "series?q=saga&publisherId=image")) {
            val response = client.get("$API_V1/catalog/$path")
            assertEquals(HttpStatusCode.BadRequest, response.status, path)
            assertEquals("bad_request", response.body<ApplicationErrorDto>().code)
        }
        assertTrue(search.publisherQueries.isEmpty())
        assertTrue(search.seriesQueries.isEmpty())
    }

    @Test
    fun testCatalogFailuresArePassedOn() = testApplication {
        // Given
        api()
        search.error = ApplicationError.RateLimited(retryAfterSeconds = 60)

        // When
        val response = signedIn().get("$API_V1/catalog/publishers?q=image")

        // Then
        assertEquals(HttpStatusCode.TooManyRequests, response.status)
        assertEquals(60L, response.body<ApplicationErrorDto>().retryAfterSeconds)
    }
}
