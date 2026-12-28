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
import com.guturner.longbox.server.FakeMetron
import com.guturner.longbox.server.ServerUnderTest
import com.guturner.longbox.server.longboxServer
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CatalogSearchRoutesTest {

    private val image = ComicBookPublisherDto(FakeMetron.publisherId("Image"), "Image")
    private val saga = FakeMetron.Issue(
        140_000,
        "85823000001100111",
        "Saga",
        "1",
        seriesId = 500,
        publisher = "Image",
        arcs = listOf(FakeMetron.Arc(42, "Knightfall")),
    )
    private val savageAvengers = FakeMetron.Issue(150_000, "75960609999900111", "Savage Avengers", "1", seriesId = 600, publisher = "Marvel")

    /** Two years' August Conans, listed under the one newsstand code. */
    private val conans = listOf(16_459L, 8_565L).map {
        FakeMetron.Issue(it, "07148602498908", "Conan the Barbarian", "$it", seriesId = 700, publisher = "Marvel")
    }

    private fun longbox(test: suspend ServerUnderTest.() -> Unit) = longboxServer {
        metron.issues += listOf(saga, savageAvengers) + conans
        test()
    }

    /** What Metron was asked at [path], as (parameter, value) pairs. */
    private fun ServerUnderTest.askedMetron(path: String) = metron.requests.filter { it.url.encodedPath == "/api/$path/" }.map { asked ->
        asked.url.parameters.entries().associate { (name, values) ->
            name to
                values.single()
        }
    }

    @Test
    fun testSearchRequiresSignIn() = longbox {
        // When
        val response = jsonClient().get("$API_V1/catalog/publishers?q=image")

        // Then
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertTrue(metron.requests.isEmpty())
    }

    @Test
    fun testSearchPublishers() = longbox {
        // When
        val response = signedIn().get("$API_V1/catalog/publishers?q=%20imag%20")

        // Then
        assertEquals(PublisherSearchResponse(listOf(image)), response.body<PublisherSearchResponse>())
        assertEquals(listOf(mapOf("name" to "imag")), askedMetron("publisher"))
    }

    @Test
    fun testSearchStoryArcs() = longbox {
        // When
        val response = signedIn().get("$API_V1/catalog/arcs?q=%20knight%20")

        // Then
        assertEquals(StoryArcSearchResponse(listOf(StoryArcRefDto(42, "Knightfall"))), response.body<StoryArcSearchResponse>())
        assertEquals(listOf(mapOf("name" to "knight")), askedMetron("arc"))
    }

    @Test
    fun testATooLongArcSearchIsRefused() = longbox {
        // When
        val response = signedIn().get("$API_V1/catalog/arcs?q=" + "a".repeat(101))

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue(metron.requests.isEmpty())
    }

    @Test
    fun testSearchIssuesInASeries() = longbox {
        // When
        val response = signedIn().get("$API_V1/catalog/issues?seriesId=500&number=%201%20")

        // Then
        assertEquals(listOf(140_000L), response.body<IssueSearchResponse>().issues.map { it.id })
        assertEquals(listOf(mapOf("series_id" to "500", "number" to "1")), askedMetron("issue"))
    }

    @Test
    fun testSearchIssuesByBarcode() = longbox {
        // When: a newsstand code, every year's August Conan (FIX-101)
        val response = signedIn().get("$API_V1/catalog/issues?barcode=07148602498908")

        // Then
        assertEquals(listOf(16_459L, 8_565L), response.body<IssueSearchResponse>().issues.map { it.id })
    }

    @Test
    fun testBadBarcodeSearchesNeverReachTheCatalog() = longbox {
        // Given
        val client = signedIn()

        // When
        val letters = client.get("$API_V1/catalog/issues?barcode=0714860249x908")
        val long = client.get("$API_V1/catalog/issues?barcode=${"7".repeat(18)}")

        // Then
        assertEquals(listOf(HttpStatusCode.BadRequest, HttpStatusCode.BadRequest), listOf(letters.status, long.status))
        assertTrue(metron.requests.isEmpty())
    }

    @Test
    fun testBadIssueSearchesNeverReachTheCatalog() = longbox {
        // Given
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
        assertTrue(metron.requests.isEmpty())
    }

    @Test
    fun testSearchSeriesAcrossPublishers() = longbox {
        // When
        val response = signedIn().get("$API_V1/catalog/series?q=sa")

        // Then
        assertEquals(listOf(500L, 600L), response.body<SeriesSearchResponse>().series.map { it.id })
        assertEquals(listOf(mapOf("name" to "sa")), askedMetron("series"))
    }

    @Test
    fun testSearchSeriesWithinAPublisher() = longbox {
        // When
        val response = signedIn().get("$API_V1/catalog/series?publisherId=${image.id}")

        // Then
        assertEquals(
            listOf(ComicBookSeriesSummaryDto(500, "Saga (2024)", image, 2024, 1)),
            response.body<SeriesSearchResponse>().series,
        )
        assertEquals(listOf(mapOf("publisher_id" to "${image.id}")), askedMetron("series"))
    }

    @Test
    fun testBadSearchesNeverReachTheCatalog() = longbox {
        // Given
        val client = signedIn()
        val overlong = "x".repeat(MAX_SEARCH_QUERY_LENGTH + 1)

        // When / Then
        for (path in listOf("publishers?q=$overlong", "series?q=$overlong", "series?q=saga&publisherId=image")) {
            val response = client.get("$API_V1/catalog/$path")
            assertEquals(HttpStatusCode.BadRequest, response.status, path)
            assertEquals("bad_request", response.body<ApplicationErrorDto>().code)
        }
        assertTrue(metron.requests.isEmpty())
    }

    @Test
    fun testCatalogFailuresArePassedOn() = longbox {
        // Given
        metron.failWith = HttpStatusCode.TooManyRequests
        metron.retryAfterSeconds = 60

        // When
        val response = signedIn().get("$API_V1/catalog/publishers?q=image")

        // Then
        assertEquals(HttpStatusCode.TooManyRequests, response.status)
        assertEquals(60L, response.body<ApplicationErrorDto>().retryAfterSeconds)
    }
}
