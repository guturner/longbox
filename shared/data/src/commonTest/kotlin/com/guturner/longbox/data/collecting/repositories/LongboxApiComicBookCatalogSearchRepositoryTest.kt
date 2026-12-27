package com.guturner.longbox.data.collecting.repositories

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class LongboxApiComicBookCatalogSearchRepositoryTest {

    private val scope = TestScope(UnconfinedTestDispatcher())
    private val image = ComicBookPublisher(PublisherId(7), "Image")

    /** Every request the apps sent, in order. */
    private val requests = mutableListOf<HttpRequestData>()

    /** When set, the server answers every request with this status. */
    private var failure: HttpStatusCode? = null

    private val apiClient = LongboxApiClient(MockEngine { request -> server(request) }, "http://longbox.test", SessionTransport.CookieSession)

    private val search = LongboxApiComicBookCatalogSearchRepository(apiClient)

    private fun MockRequestHandleScope.server(request: HttpRequestData): HttpResponseData {
        requests += request
        failure?.let { return respond("", it) }
        return when (request.url.encodedPath) {
            "$API_V1/catalog/publishers" -> ok("""{"publishers":[{"id":7,"name":"Image"}]}""")

            "$API_V1/catalog/arcs" -> ok("""{"arcs":[{"id":42,"name":"Knightfall"}]}""")

            "$API_V1/catalog/series" -> ok("""{"series":[{"id":500,"displayName":"Saga (2012)","publisher":{"id":7,"name":"Image"},"yearBegan":2012}]}""")

            "$API_V1/catalog/issues", "$API_V1/catalog/issues/by-barcode" -> ok(
                """{"issues":[{"id":140000,"publisher":{"id":2,"name":"DC Comics"},"series":{"id":500,"name":"Batman","sortName":"Batman",""" +
                    """"volume":1,"yearBegan":2024},"number":"1","coverA":{"name":"Cover A"}}]}""",
            )

            "$API_V1/releases" -> ok("""{"from":"2024-10-02","to":"2024-10-08","comics":[]}""")

            else -> respond("", HttpStatusCode.NotFound)
        }
    }

    private fun MockRequestHandleScope.ok(body: String) =
        respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))

    @Test
    fun testSearchPublishersSendsTheQuery() = runTest {
        // When
        val result = search.searchPublishers("ima")

        // Then
        assertEquals(Result.Success(listOf(image)), result)
        assertEquals("ima", requests.single().url.parameters["q"])
    }

    @Test
    fun testSearchStoryArcsSendsTheQuery() = runTest {
        // When
        val result = search.searchStoryArcs("knight")

        // Then
        assertEquals(Result.Success(listOf(StoryArcRef(StoryArcId(42), "Knightfall"))), result)
        assertEquals("knight", requests.single().url.parameters["q"])
    }

    @Test
    fun testSearchSeriesAcrossPublishersSendsNoPublisherId() = runTest {
        // When
        val result = search.searchSeries("saga")

        // Then
        assertEquals(Result.Success(listOf(ComicBookSeriesSummary(ComicBookSeriesId(500), "Saga (2012)", image, yearBegan = 2012))), result)
        assertEquals("saga", requests.single().url.parameters["q"])
        assertEquals(null, requests.single().url.parameters["publisherId"])
    }

    @Test
    fun testSearchSeriesWithinAPublisherSendsItsId() = runTest {
        // When
        search.searchSeries("", PublisherId(7))

        // Then
        assertEquals("7", requests.single().url.parameters["publisherId"])
        assertEquals("", requests.single().url.parameters["q"])
    }

    @Test
    fun testSearchIssuesSendsTheSeriesAndNumber() = runTest {
        // When
        val result = search.searchIssues(ComicBookSeriesId(500), " 1 ")

        // Then
        assertEquals(listOf(ComicBookId(140_000)), assertIs<Result.Success<List<ComicBook>>>(result).value.map { it.id })
        assertEquals("500", requests.single().url.parameters["seriesId"])
        assertEquals("1", requests.single().url.parameters["number"])
    }

    @Test
    fun testSearchFailureIsReturned() = runTest {
        // Given
        failure = HttpStatusCode.ServiceUnavailable

        // When
        val result = search.searchPublishers("ima")

        // Then
        assertIs<Result.Failure>(result)
    }

    @Test
    fun testSearchIssuesByBarcodeSendsIt() = runTest {
        // When (FIX-101)
        val result = search.searchIssuesByBarcode("07148602498902")

        // Then
        assertEquals(listOf(ComicBookId(140_000)), assertIs<Result.Success<List<ComicBook>>>(result).value.map { it.id })
        assertEquals("07148602498902", requests.single().url.parameters["barcode"])
    }
}
