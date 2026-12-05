package com.guturner.longbox.data.collecting.repositories

import com.guturner.longbox.contract.collecting.dtos.MAX_RELEASE_PUBLISHERS
import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.stores.InMemoryKeyValueStore
import com.guturner.longbox.data.session.entities.SessionTransport
import com.guturner.longbox.domain.collecting.entities.CalendarDate
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.Result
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

class LongboxApiComicBookCatalogRepositoryTest {

    private val scope = TestScope(UnconfinedTestDispatcher())
    private val image = ComicBookPublisher(PublisherId(7), "Image")

    /** Every request the apps sent, in order. */
    private val requests = mutableListOf<HttpRequestData>()

    /** When set, the server answers every request with this status. */
    private var failure: HttpStatusCode? = null

    private val apiClient = LongboxApiClient(MockEngine { request -> server(request) }, "http://longbox.test", SessionTransport.CookieSession)

    private fun MockRequestHandleScope.server(request: HttpRequestData): HttpResponseData {
        requests += request
        failure?.let { return respond("", it) }
        return when (request.url.encodedPath) {
            "$API_V1/catalog/publishers" -> ok("""{"publishers":[{"id":7,"name":"Image"}]}""")
            "$API_V1/catalog/series" -> ok("""{"series":[{"id":500,"displayName":"Saga (2012)","publisher":{"id":7,"name":"Image"},"yearBegan":2012}]}""")
            "$API_V1/releases" -> ok("""{"from":"2024-10-02","to":"2024-10-08","comics":[]}""")
            else -> respond("", HttpStatusCode.NotFound)
        }
    }

    private fun MockRequestHandleScope.ok(body: String) =
        respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))

    @Test
    fun testReleasesAskForEachPublisher() = runTest {
        // When
        val result = catalog().findComicBookReleasesInRange(CalendarDate(2024, 10, 2), CalendarDate(2024, 10, 8), setOf("Image", "Oni Press"))

        // Then
        assertEquals(Result.Success(emptyList<ComicBook>()), result)
        val releases = requests.single { it.url.encodedPath == "$API_V1/releases" }
        assertEquals(listOf("Image", "Oni Press"), releases.url.parameters.getAll("publisher"))
        assertEquals("2024-10-02", releases.url.parameters["from"])
    }

    @Test
    fun testReleasesWithoutPublishersAskForTheServersDefaults() = runTest {
        // When
        catalog().findComicBookReleasesInRange(CalendarDate(2024, 10, 2), CalendarDate(2024, 10, 8))

        // Then
        val releases = requests.single { it.url.encodedPath == "$API_V1/releases" }
        assertEquals(null, releases.url.parameters.getAll("publisher"))
    }

    @Test
    fun testReleasesForALongPullListAreSplitToFitTheServersCap() = runTest {
        // Given
        val publishers = (1..MAX_RELEASE_PUBLISHERS + 1).map { "Publisher $it" }.toSet()

        // When
        val result = catalog().findComicBookReleasesInRange(CalendarDate(2024, 10, 2), CalendarDate(2024, 10, 8), publishers)

        // Then
        assertIs<Result.Success<*>>(result)
        val batches = requests.filter { it.url.encodedPath == "$API_V1/releases" }.map { it.url.parameters.getAll("publisher").orEmpty() }
        assertEquals(listOf(MAX_RELEASE_PUBLISHERS, 1), batches.map { it.size })
        assertEquals(publishers, batches.flatten().toSet())
    }

    @Test
    fun testReleasesFailureIsReturned() = runTest {
        // Given
        failure = HttpStatusCode.BadGateway

        // When
        val result = catalog().findComicBookReleasesInRange(CalendarDate(2024, 10, 2), CalendarDate(2024, 10, 8), setOf("Image"))

        // Then
        assertIs<Result.Failure>(result)
    }

    private fun catalog() = LongboxApiComicBookCatalogRepository(
        apiClient,
        OfflineFirstComicBookCollectionRepository(apiClient, InMemoryKeyValueStore(), scope) { 0L },
    )
}
