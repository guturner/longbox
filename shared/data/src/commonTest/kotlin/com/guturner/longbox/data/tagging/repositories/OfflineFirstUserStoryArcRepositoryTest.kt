package com.guturner.longbox.data.tagging.repositories

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.tagging.dtos.AttachUserStoryArcRequest
import com.guturner.longbox.contract.tagging.dtos.SaveUserStoryArcRequest
import com.guturner.longbox.contract.tagging.dtos.UserStoryArcDto
import com.guturner.longbox.contract.tagging.dtos.UserStoryArcListResponse
import com.guturner.longbox.contract.tagging.dtos.UserStoryArcSortDto
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.constants.LocalStoreKeys
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.data.common.stores.InMemoryKeyValueStore
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.constants.UserStoryArcColor
import com.guturner.longbox.domain.tagging.constants.UserStoryArcSortField
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** FEAT-33: the arcs list comes from the server and is kept on the device. */
class OfflineFirstUserStoryArcRepositoryTest {

    private val scope = TestScope(UnconfinedTestDispatcher())
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    /** The account's list as the server has it. */
    private var serverArcs = listOf(UserStoryArcDto("a1", "Reading order"))

    /** The order the account chose (FIX-98); null for none, or a server older than that. */
    private var serverSort: UserStoryArcSortDto? = null
    private var sortStatus = HttpStatusCode.OK
    private var online = true
    private var deleteStatus = HttpStatusCode.NoContent
    private val requests = mutableListOf<HttpRequestData>()
    private val bodies = mutableListOf<String>()

    private val engine = MockEngine { request -> server(request) }

    private fun newRepo(store: InMemoryKeyValueStore = InMemoryKeyValueStore()) =
        OfflineFirstUserStoryArcRepository(LongboxApiClient(engine, "http://longbox.test", SessionTransport.CookieSession), store, scope)

    private val knightfall = UserStoryArcDraft("Knightfall", color = UserStoryArcColor.RED, catalogId = StoryArcId(42))

    @Test
    fun testRefreshShowsTheAccountsList() = runTest {
        // Given
        val repo = newRepo()

        // When
        val result = repo.refreshArcs()

        // Then
        assertEquals(Result.Success(Unit), result)
        assertEquals(listOf(UserStoryArc(UserStoryArcId("a1"), "Reading order")), repo.observeArcs().first())
    }

    @Test
    fun testTheListIsKeptForAwayFromHome() = runTest {
        // Given
        val store = InMemoryKeyValueStore()
        newRepo(store).refreshArcs()
        online = false

        // When
        val later = newRepo(store)
        val refreshed = later.refreshArcs()

        // Then
        assertEquals(Result.Failure(ApplicationError.Offline), refreshed)
        assertEquals(listOf("Reading order"), later.observeArcs().first().map { it.name })
    }

    @Test
    fun testCreateSendsTheArcAndAddsItByName() = runTest {
        // Given
        val repo = newRepo()
        repo.refreshArcs()

        // When
        val result = repo.createArc(knightfall)

        // Then
        assertEquals("Knightfall", assertIs<Result.Success<UserStoryArc>>(result).value.name)
        assertEquals(
            SaveUserStoryArcRequest("Knightfall", color = "RED", catalogId = 42),
            json.decodeFromString(SaveUserStoryArcRequest.serializer(), bodies.single()),
        )
        assertEquals(listOf("Knightfall", "Reading order"), repo.observeArcs().first().map { it.name })
    }

    @Test
    fun testUpdateReplacesTheArc() = runTest {
        // Given
        val repo = newRepo()
        repo.refreshArcs()

        // When
        repo.updateArc(UserStoryArcId("a1"), UserStoryArcDraft("Bat reading order", color = UserStoryArcColor.BLUE))

        // Then
        assertEquals(HttpMethod.Put, requests.last().method)
        assertEquals("$API_V1/story-arcs/a1", requests.last().url.encodedPath)
        assertEquals(listOf(UserStoryArc(UserStoryArcId("a1"), "Bat reading order", color = UserStoryArcColor.BLUE)), repo.observeArcs().first())
    }

    @Test
    fun testARefusedSaveChangesNothing() = runTest {
        // Given
        val repo = newRepo()
        repo.refreshArcs()

        // When
        val result = repo.createArc(UserStoryArcDraft("Reading order"))

        // Then
        assertEquals(Result.Failure(ApplicationError.InvalidInput("You already have one.")), result)
        assertEquals(1, repo.observeArcs().first().size)
    }

    @Test
    fun testDeleteTakesTheArcOffTheList() = runTest {
        // Given
        val repo = newRepo()
        repo.refreshArcs()

        // When
        val result = repo.deleteArc(UserStoryArcId("a1"))

        // Then
        assertEquals(Result.Success(Unit), result)
        assertTrue(repo.observeArcs().first().isEmpty())
    }

    @Test
    fun testDeletingAnArcAlreadyGoneCountsAsDone() = runTest {
        // Given: deleted on another device
        val repo = newRepo()
        repo.refreshArcs()
        deleteStatus = HttpStatusCode.NotFound

        // When
        val result = repo.deleteArc(UserStoryArcId("a1"))

        // Then
        assertEquals(Result.Success(Unit), result)
        assertTrue(repo.observeArcs().first().isEmpty())
    }

    @Test
    fun testDeleteWhileAwayKeepsTheArc() = runTest {
        // Given
        val repo = newRepo()
        repo.refreshArcs()
        online = false

        // When
        val result = repo.deleteArc(UserStoryArcId("a1"))

        // Then
        assertEquals(Result.Failure(ApplicationError.Offline), result)
        assertEquals(1, repo.observeArcs().first().size)
    }

    @Test
    fun testAttachAndDetach() = runTest {
        // Given
        val repo = newRepo()

        // When
        val attached = repo.attachArc(UserStoryArcId("a1"), listOf(ComicBookCollectionEntryId("e1"), ComicBookCollectionEntryId("e2")))
        val detached = repo.detachArc(UserStoryArcId("a1"), ComicBookCollectionEntryId("e1"))

        // Then
        assertEquals(Result.Success(Unit), attached)
        assertEquals(Result.Success(Unit), detached)
        assertEquals(AttachUserStoryArcRequest(listOf("e1", "e2")), json.decodeFromString(AttachUserStoryArcRequest.serializer(), bodies.single()))
        assertEquals(listOf("$API_V1/story-arcs/a1/entries", "$API_V1/story-arcs/a1/entries/e1"), requests.map { it.url.encodedPath })
    }

    @Test
    fun testAttachWhileAwayFails() = runTest {
        // Given
        online = false

        // When
        val result = newRepo().attachArc(UserStoryArcId("a1"), listOf(ComicBookCollectionEntryId("e1")))

        // Then
        assertEquals(Result.Failure(ApplicationError.Offline), result)
    }

    @Test
    fun testAGarbledSavedListIsIgnored() = runTest {
        // Given
        val store = InMemoryKeyValueStore()
        store.write(LocalStoreKeys.STORY_ARCS, "not json")

        // Then
        assertTrue(newRepo(store).observeArcs().first().isEmpty())
    }

    @Test
    fun testTheSortIsTheDefaultUntilOneIsChosen() = runTest {
        // Given
        val repo = newRepo()

        // When
        repo.refreshArcs()

        // Then
        assertEquals(UserStoryArcSort.DEFAULT, repo.observeSort().first())
    }

    @Test
    fun testTheAccountsSortComesWithTheList() = runTest {
        // Given: chosen on another device
        serverSort = UserStoryArcSortDto("NAME", ascending = false)
        val repo = newRepo()

        // When
        repo.refreshArcs()

        // Then
        assertEquals(UserStoryArcSort(UserStoryArcSortField.NAME, ascending = false), repo.observeSort().first())
    }

    @Test
    fun testSavingASortSendsItAndShowsIt() = runTest {
        // Given
        val repo = newRepo()
        val byName = UserStoryArcSort(UserStoryArcSortField.NAME)

        // When
        val result = repo.saveSort(byName)

        // Then
        assertEquals(Result.Success(Unit), result)
        assertEquals(byName, repo.observeSort().first())
        assertEquals(UserStoryArcSortDto("NAME", ascending = true), serverSort)
        assertEquals(HttpMethod.Put, requests.last().method)
    }

    @Test
    fun testASortTheServerRefusesIsPutBack() = runTest {
        // Given
        serverSort = UserStoryArcSortDto("NAME")
        val repo = newRepo()
        repo.refreshArcs()
        sortStatus = HttpStatusCode.InternalServerError

        // When
        val result = repo.saveSort(UserStoryArcSort(UserStoryArcSortField.ALIAS, ascending = false))

        // Then
        assertIs<Result.Failure>(result)
        assertEquals(UserStoryArcSort(UserStoryArcSortField.NAME), repo.observeSort().first())
    }

    @Test
    fun testASortSavedWhileAwayIsPutBack() = runTest {
        // Given
        val repo = newRepo()
        online = false

        // When
        val result = repo.saveSort(UserStoryArcSort(UserStoryArcSortField.NAME))

        // Then
        assertEquals(Result.Failure(ApplicationError.Offline), result)
        assertEquals(UserStoryArcSort.DEFAULT, repo.observeSort().first())
    }

    @Test
    fun testTheSortIsKeptForAwayFromHome() = runTest {
        // Given
        val store = InMemoryKeyValueStore()
        newRepo(store).saveSort(UserStoryArcSort(UserStoryArcSortField.NAME, ascending = false))
        online = false

        // When
        val later = newRepo(store)

        // Then
        assertEquals(UserStoryArcSort(UserStoryArcSortField.NAME, ascending = false), later.observeSort().first())
    }

    @Test
    fun testAServerWithoutSortsKeepsTheDevicesSort() = runTest {
        // Given: one chosen, then a list from a server older than FIX-98
        val repo = newRepo()
        repo.saveSort(UserStoryArcSort(UserStoryArcSortField.NAME))
        serverSort = null

        // When
        repo.refreshArcs()

        // Then
        assertEquals(UserStoryArcSort(UserStoryArcSortField.NAME), repo.observeSort().first())
    }

    @Test
    fun testASortFieldThisVersionDoesntKnowShowsTheDefault() = runTest {
        // Given: chosen on a newer version of the app
        serverSort = UserStoryArcSortDto("PUBLISHER")
        val repo = newRepo()

        // When
        repo.refreshArcs()

        // Then
        assertEquals(UserStoryArcSort.DEFAULT, repo.observeSort().first())
    }

    @Test
    fun testAListSavedBeforeSortsStillLoads() = runTest {
        // Given: kept on the device by a version before FIX-98
        val store = InMemoryKeyValueStore()
        store.write(LocalStoreKeys.STORY_ARCS, """{"arcs":[{"id":"a1","name":"Reading order"}]}""")

        // When
        val repo = newRepo(store)

        // Then
        assertEquals(listOf("Reading order"), repo.observeArcs().first().map { it.name })
        assertEquals(UserStoryArcSort.DEFAULT, repo.observeSort().first())
    }

    private fun MockRequestHandleScope.server(request: HttpRequestData): HttpResponseData {
        check(online) { "unreachable" }
        requests += request
        (request.body as? TextContent)?.let { bodies += it.text }
        val path = request.url.encodedPath
        return when {
            request.method == HttpMethod.Get && path == "$API_V1/story-arcs" ->
                respond(
                    json.encodeToString(UserStoryArcListResponse.serializer(), UserStoryArcListResponse(serverArcs, serverSort)),
                    HttpStatusCode.OK,
                    jsonHeaders,
                )

            request.method == HttpMethod.Put && path == "$API_V1/story-arcs/sort" -> {
                if (sortStatus != HttpStatusCode.OK) return respond("""{"code":"unexpected","message":"No."}""", sortStatus, jsonHeaders)
                serverSort = json.decodeFromString(UserStoryArcSortDto.serializer(), bodies.last())
                respond(bodies.last(), HttpStatusCode.OK, jsonHeaders)
            }

            request.method == HttpMethod.Post && path == "$API_V1/story-arcs" -> {
                val body = json.decodeFromString(SaveUserStoryArcRequest.serializer(), bodies.last())
                if (serverArcs.any { it.name == body.name }) {
                    return respond("""{"code":"bad_request","message":"You already have one."}""", HttpStatusCode.BadRequest, jsonHeaders)
                }
                val created = UserStoryArcDto("a${serverArcs.size + 1}", body.name, body.description, body.imageUrl, body.color, body.catalogId)
                serverArcs = serverArcs + created
                respond(json.encodeToString(UserStoryArcDto.serializer(), created), HttpStatusCode.Created, jsonHeaders)
            }

            request.method == HttpMethod.Put -> {
                val body = json.decodeFromString(SaveUserStoryArcRequest.serializer(), bodies.last())
                val updated = UserStoryArcDto(path.substringAfterLast('/'), body.name, body.description, body.imageUrl, body.color, body.catalogId)
                respond(json.encodeToString(UserStoryArcDto.serializer(), updated), HttpStatusCode.OK, jsonHeaders)
            }

            request.method == HttpMethod.Delete && path.contains("/entries/") -> respond("", HttpStatusCode.NoContent)

            request.method == HttpMethod.Delete -> respond("", deleteStatus)

            request.method == HttpMethod.Post && path.endsWith("/entries") -> respond("", HttpStatusCode.NoContent)

            else -> respond("", HttpStatusCode.NotFound)
        }
    }
}
