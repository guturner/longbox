package com.guturner.longbox.data.collecting.repositories

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.common.MAX_RELEASE_PUBLISHERS
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.data.common.stores.InMemoryKeyValueStore
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.crediting.entities.ComicBookCreator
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

            "/healthz" -> respond("ok", HttpStatusCode.OK)

            "$API_V1/collection" -> ok("""{"entries":[]}""")

            "$API_V1/creators/4" -> ok("""{"id":4,"name":"Scott Snyder","bio":"Wrote Batman."}""")

            "$API_V1/arcs/61292" -> request.url.parameters["source"].let { source ->
                ok("""{"id":61292,"name":"${if (source == "comicvine") "DC K.O." else "Metron's arc"}"${source?.let { ",\"source\":\"$it\"" }.orEmpty()}}""")
            }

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

    @Test
    fun testAnArcIsAskedForFromItsCatalog() = runTest {
        // Given
        val catalog = catalog()

        // When (FEAT-45)
        val comicVine = catalog.findStoryArcById(StoryArcId(61292, IntegrationId.COMICVINE))
        val metron = catalog.findStoryArcById(StoryArcId(61292))

        // Then: Metron's needs no source, as before
        assertEquals(Result.Success(StoryArc(StoryArcId(61292, IntegrationId.COMICVINE), "DC K.O.", null, null)), comicVine)
        assertEquals(Result.Success(StoryArc(StoryArcId(61292), "Metron's arc", null, null)), metron)
        val arcRequests = requests.filter { it.url.encodedPath == "$API_V1/arcs/61292" }
        assertEquals(listOf("comicvine", null), arcRequests.map { it.url.parameters["source"] })
    }

    /** The on-device copy of the library, which the catalog falls back on. */
    private val library = OfflineFirstComicBookCollectionRepository(apiClient, InMemoryKeyValueStore(), scope) { 0L }

    private fun catalog() = LongboxApiComicBookCatalogRepository(apiClient, library)

    @Test
    fun testCreatorsAndArcsSeenBeforeCanBeReadWithNoSignal() = runTest {
        // Given: both looked at once, at home
        library.syncNow()
        val catalog = catalog()
        val creator = catalog.findComicBookCreatorById(ComicBookCreatorId(4))
        val arc = catalog.findStoryArcById(StoryArcId(61292, IntegrationId.COMICVINE))

        // When: roaming
        failure = HttpStatusCode.ServiceUnavailable

        // Then
        assertEquals("Wrote Batman.", assertIs<Result.Success<ComicBookCreator>>(creator).value.bio)
        assertEquals(creator, catalog.findComicBookCreatorById(ComicBookCreatorId(4)))
        assertEquals(arc, catalog.findStoryArcById(StoryArcId(61292, IntegrationId.COMICVINE)))
        assertEquals(Result.Failure(ApplicationError.Offline), catalog.findStoryArcById(StoryArcId(61292)), "Metron's arc 61292 is another one")
        assertEquals(Result.Failure(ApplicationError.Offline), catalog.findComicBookCreatorById(ComicBookCreatorId(5)))
    }
}
