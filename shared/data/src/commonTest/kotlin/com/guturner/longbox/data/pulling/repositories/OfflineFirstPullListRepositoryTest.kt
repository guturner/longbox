package com.guturner.longbox.data.pulling.repositories

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.pulling.dtos.PullListChangeDto
import com.guturner.longbox.contract.pulling.dtos.PullListChangesRequest
import com.guturner.longbox.contract.pulling.dtos.PullListEntryDto
import com.guturner.longbox.contract.pulling.dtos.PullListMarkDto
import com.guturner.longbox.contract.pulling.dtos.PullListMarkKind
import com.guturner.longbox.contract.pulling.dtos.PullListResponse
import com.guturner.longbox.contract.pulling.mappers.PullListMapper
import com.guturner.longbox.data.Fixtures
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.constants.LocalStoreKeys
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.data.common.stores.InMemoryKeyValueStore
import com.guturner.longbox.data.tasking.repositories.InMemoryAsyncTaskHistoryRepository
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.SeriesExclusion
import com.guturner.longbox.domain.tasking.constants.AsyncTaskOutcome
import com.guturner.longbox.domain.tasking.constants.AsyncTaskStatus
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OfflineFirstPullListRepositoryTest {

    private val json = Json { ignoreUnknownKeys = true }

    /** The account's pull list as the server has it. */
    private var server = PullListResponse()

    /** Every change list the server was sent, and how many times the pull list was fetched. */
    private val sentChanges = mutableListOf<List<PullListChangeDto>>()
    private var fetches = 0

    /** When true, the server can't be reached. */
    private var offline = false

    /** When set, the server refuses changes with this status. */
    private var refusal: HttpStatusCode? = null

    /** When set, the server waits for it before answering a change. */
    private var gate: CompletableDeferred<Unit>? = null

    /** When set, the server answers changes with this body instead of the pull list. */
    private var garbledReply: String? = null

    private val store = InMemoryKeyValueStore()

    /** The fake server answers on the test's scheduler, so running the test's work runs the server's too. */
    private val dispatcher = StandardTestDispatcher(TestCoroutineScheduler())

    private val engine = MockEngine(
        MockEngineConfig().apply {
            dispatcher = this@OfflineFirstPullListRepositoryTest.dispatcher
            addHandler { request -> server(request) }
        },
    )

    private val apiClient = LongboxApiClient(engine, "http://longbox.test", SessionTransport.CookieSession)

    private val week = CalendarDate(2024, 10, 2)
    private val dc = PullListEntry.ByPublisher("DC Comics")
    private val dcWithoutBatman = PullListEntry.ByPublisher("DC Comics", listOf(SeriesExclusion(ComicBookSeriesId(10), "Batman (2016)")))
    private val sagaRun = PullListEntry.BySeries(ComicBookSeriesId(500), "Saga (2012)", "Image", fromIssue = "55")

    private suspend fun MockRequestHandleScope.server(request: HttpRequestData): HttpResponseData {
        if (offline) throw IllegalStateException("No route to host")
        return when {
            request.url.encodedPath == "$API_V1/pull-list" && request.method == HttpMethod.Get -> {
                fetches++
                ok(json.encodeToString(PullListResponse.serializer(), server))
            }

            request.url.encodedPath == "$API_V1/pull-list/changes" -> {
                gate?.await()
                refusal?.let { return respond("""{"code":"bad_request","message":"No."}""", it, jsonHeaders) }
                val changes = json.decodeFromString(PullListChangesRequest.serializer(), (request.body as TextContent).text).changes
                sentChanges += changes
                server = changes.fold(server) { list, change -> list.applying(change) }
                ok(garbledReply ?: json.encodeToString(PullListResponse.serializer(), server))
            }

            else -> respond("", HttpStatusCode.NotFound)
        }
    }

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    private fun MockRequestHandleScope.ok(body: String) = respond(body, HttpStatusCode.OK, jsonHeaders)

    /** A repository that has finished loading and taking the server's pull list. */
    private fun TestScope.repository(): OfflineFirstPullListRepository = OfflineFirstPullListRepository(apiClient, store, backgroundScope).also { runCurrent() }

    private fun dto(entry: PullListEntry): PullListEntryDto = PullListMapper.asPullListEntryDto(entry)

    @Test
    fun testOpeningTakesTheAccountsPullList() = runTest(dispatcher) {
        // Given: another device already added DC and picked up a comic
        server = PullListResponse(listOf(dto(dc)), listOf(PullListMarkDto(week.toString(), 7, PullListMarkKind.PICKED_UP)))

        // When
        val repo = repository()

        // Then
        assertEquals(listOf<PullListEntry>(dc), repo.observePullList().first())
        assertEquals(setOf(ComicBookId(7)), repo.observeThisWeekPickUps(week).first())
        assertEquals(1, fetches)
    }

    @Test
    fun testChangesShowAtOnceAndAreSaved() = runTest(dispatcher) {
        // Given
        val repo = repository()

        // When
        repo.addToPullList(dc)
        repo.addToPullList(sagaRun)
        repo.removeFromPullList(dc)

        // Then
        assertEquals(listOf<PullListEntry>(sagaRun), repo.observePullList().first())
        assertEquals(listOf(dto(sagaRun)), server.entries)
        assertEquals(3, sentChanges.size)
    }

    @Test
    fun testAnEntryWithTheSameKeyReplacesTheOldOne() = runTest(dispatcher) {
        // Given
        val repo = repository()
        repo.addToPullList(dc)
        repo.addToPullList(sagaRun)

        // When
        repo.addToPullList(dcWithoutBatman)

        // Then: in the same place
        assertEquals(listOf<PullListEntry>(dcWithoutBatman, sagaRun), repo.observePullList().first())
        assertEquals(listOf(dto(dcWithoutBatman), dto(sagaRun)), server.entries)
    }

    @Test
    fun testTogglesAreSentAsTheirResult() = runTest(dispatcher) {
        // Given
        val repo = repository()
        val picked = PullListMarkDto(week.toString(), 7, PullListMarkKind.PICKED_UP)

        // When
        repo.togglePickedUp(week, ComicBookId(7))
        repo.togglePickedUp(week, ComicBookId(7))
        repo.togglePickedUp(week, ComicBookId(7))

        // Then: replaying them in any order elsewhere can't flip the wrong way
        assertEquals(
            listOf<PullListChangeDto>(PullListChangeDto.Mark(picked, true), PullListChangeDto.Mark(picked, false), PullListChangeDto.Mark(picked, true)),
            sentChanges.flatten(),
        )
        assertEquals(setOf(ComicBookId(7)), repo.observeThisWeekPickUps(week).first())
    }

    @Test
    fun testPickUpsAndSkipsAreSeparateAndKeptPerWeek() = runTest(dispatcher) {
        // Given
        val repo = repository()
        val nextWeek = CalendarDate(2024, 10, 9)

        // When
        repo.togglePickedUp(week, ComicBookId(1))
        repo.toggleSkipped(week, ComicBookId(2))
        repo.toggleSkipped(nextWeek, ComicBookId(3))
        repo.toggleSkipped(nextWeek, ComicBookId(3))

        // Then
        assertEquals(setOf(ComicBookId(1)), repo.observeThisWeekPickUps(week).first())
        assertEquals(setOf(ComicBookId(2)), repo.observeThisWeekSkips(week).first())
        assertEquals(emptySet<ComicBookId>(), repo.observeThisWeekPickUps(nextWeek).first())
        assertEquals(emptySet<ComicBookId>(), repo.observeThisWeekSkips(nextWeek).first())
    }

    @Test
    fun testChangesMadeOfflineWaitAndAreSentOnRefresh() = runTest(dispatcher) {
        // Given
        val repo = repository()
        offline = true

        // When
        repo.addToPullList(dc)
        repo.toggleSkipped(week, ComicBookId(2))
        val offlineRefresh = repo.refreshPullList()
        offline = false
        val refresh = repo.refreshPullList()

        // Then
        assertEquals(ApplicationError.Offline, assertIs<Result.Failure>(offlineRefresh).error)
        assertEquals(Result.Success(Unit), refresh)
        assertEquals(listOf(dto(dc)), server.entries)
        assertEquals(listOf(PullListMarkDto(week.toString(), 2, PullListMarkKind.SKIPPED)), server.marks)
        assertEquals("[]", store.read(LocalStoreKeys.PENDING_PULL_LIST_CHANGES))
    }

    @Test
    fun testUnsentChangesSurviveARestart() = runTest(dispatcher) {
        // Given
        offline = true
        repository().addToPullList(sagaRun)

        // When: the app restarts, still offline, then gets back online
        val restarted = repository()
        val shownWhileOffline = restarted.observePullList().first()
        offline = false
        restarted.refreshPullList()

        // Then
        assertEquals(listOf<PullListEntry>(sagaRun), shownWhileOffline)
        assertEquals(listOf(dto(sagaRun)), server.entries)
    }

    @Test
    fun testRefreshTakesChangesMadeOnAnotherDevice() = runTest(dispatcher) {
        // Given
        val repo = repository()
        repo.addToPullList(dc)

        // When: the phone adds a title and picks up a comic
        server = server.copy(entries = server.entries + dto(sagaRun), marks = listOf(PullListMarkDto(week.toString(), 7, PullListMarkKind.PICKED_UP)))
        repo.refreshPullList()

        // Then
        assertEquals(listOf<PullListEntry>(dc, sagaRun), repo.observePullList().first())
        assertEquals(setOf(ComicBookId(7)), repo.observeThisWeekPickUps(week).first())
    }

    @Test
    fun testChangesMadeWhileOthersAreBeingSavedFollowThem() = runTest(dispatcher) {
        // Given
        val repo = repository()
        gate = CompletableDeferred()

        // When: a second change is made while the first is with the server
        val first = launch { repo.addToPullList(dc) }
        runCurrent()
        val second = launch { repo.addToPullList(sagaRun) }
        runCurrent()
        gate!!.complete(Unit)
        first.join()
        second.join()

        // Then: both reach the server, in order, and both stay on screen
        val addDc: List<PullListChangeDto> = listOf(PullListChangeDto.AddEntry(dto(dc)))
        val addSaga: List<PullListChangeDto> = listOf(PullListChangeDto.AddEntry(dto(sagaRun)))
        assertEquals(listOf(addDc, addSaga), sentChanges)
        assertEquals(listOf<PullListEntry>(dc, sagaRun), repo.observePullList().first())
        assertEquals(listOf(dto(dc), dto(sagaRun)), server.entries)
    }

    @Test
    fun testChangesTheServerRefusesAreDropped() = runTest(dispatcher) {
        // Given
        server = PullListResponse(listOf(dto(dc)))
        val repo = repository()
        refusal = HttpStatusCode.BadRequest

        // When
        repo.addToPullList(sagaRun)
        refusal = null
        repo.refreshPullList()

        // Then: retrying can't help, so the pull list goes back to the server's
        assertEquals(listOf<PullListEntry>(dc), repo.observePullList().first())
        assertTrue(sentChanges.isEmpty())
        assertEquals("[]", store.read(LocalStoreKeys.PENDING_PULL_LIST_CHANGES))
    }

    @Test
    fun testAnUnreadableAnswerKeepsTheChangesPending() = runTest(dispatcher) {
        // Given
        val repo = repository()
        garbledReply = "not json"

        // When
        repo.addToPullList(dc)
        val refresh = repo.refreshPullList()

        // Then
        assertIs<ApplicationError.Unexpected>(assertIs<Result.Failure>(refresh).error)
        assertEquals(listOf<PullListEntry>(dc), repo.observePullList().first())
        assertFalse(store.read(LocalStoreKeys.PENDING_PULL_LIST_CHANGES) == "[]")
    }

    @Test
    fun testAFailedFetchIsReported() = runTest(dispatcher) {
        // Given
        val repo = repository()
        offline = true

        // When
        val refresh = repo.refreshPullList()

        // Then
        assertEquals(ApplicationError.Offline, assertIs<Result.Failure>(refresh).error)
    }

    @Test
    fun testADeviceOnlyPullListIsCarriedOverOnce() = runTest(dispatcher) {
        // Given: what this device saved before the pull list synced
        val dcJson = """{"type":"publisher","name":"DC Comics"}"""
        val sagaJson = """{"type":"series","id":500,"name":"Saga (2012)","publisherName":"Image","fromIssue":"55"}"""
        store.write(LocalStoreKeys.LEGACY_PULL_LIST, """{"entries":[$dcJson,$sagaJson]}""")
        store.write(LocalStoreKeys.LEGACY_PULL_LIST_PICK_UPS, """{"weeks":{"2024-10-02":[7]}}""")
        store.write(LocalStoreKeys.LEGACY_PULL_LIST_SKIPS, """{"weeks":{"2024-10-02":[8]}}""")
        server = PullListResponse(listOf(dto(PullListEntry.ByPublisher("Marvel"))))

        // When
        val repo = repository()
        val again = repository()

        // Then: merged with what other devices already had, and sent only once
        assertEquals(listOf<PullListEntry>(PullListEntry.ByPublisher("Marvel"), dc, sagaRun), again.observePullList().first())
        assertEquals(setOf(ComicBookId(7)), repo.observeThisWeekPickUps(week).first())
        assertEquals(setOf(ComicBookId(8)), repo.observeThisWeekSkips(week).first())
        assertEquals(1, sentChanges.size)
        assertNull(store.read(LocalStoreKeys.LEGACY_PULL_LIST))
        assertNull(store.read(LocalStoreKeys.LEGACY_PULL_LIST_PICK_UPS))
        assertNull(store.read(LocalStoreKeys.LEGACY_PULL_LIST_SKIPS))
    }

    @Test
    fun testIsComicBookOnPullList() = runTest(dispatcher) {
        // Given
        val repo = repository()
        repo.addToPullList(dc)

        // Then
        assertTrue(repo.isComicBookOnPullList(comicBook(publisher = "DC Comics")))
        assertFalse(repo.isComicBookOnPullList(comicBook(publisher = "Marvel")))
    }

    private fun comicBook(publisher: String): ComicBook = Fixtures.makeDcComicBook().let { it.copy(publisher = it.publisher.copy(name = publisher)) }

    @Test
    fun testPausedChangesWaitTogetherAcrossARestartUntilResumed() = runTest(dispatcher) {
        // Given: one change made away from home, and its task paused (FEAT-52)
        val repo = repository()
        offline = true
        repo.addToPullList(dc)
        assertEquals(AsyncTaskStatus.WAITING, repo.observeTasks().first().single().summary.status)
        repo.observeTasks().first().single().pause()
        offline = false

        // When: another is made at home, and the app restarts
        repo.addToPullList(sagaRun)
        val restarted = repository()

        // Then: neither is sent, and both show
        assertEquals(emptyList(), sentChanges)
        assertEquals(listOf<PullListEntry>(dc, sagaRun), restarted.observePullList().first())
        val task = restarted.observeTasks().first().single()
        assertEquals(AsyncTaskStatus.PAUSED to "2 changes", task.summary.status to task.summary.subject)

        // When
        task.resume()
        runCurrent()

        // Then
        assertEquals(listOf(dto(dc), dto(sagaRun)), server.entries)
        assertEquals(emptyList(), restarted.observeTasks().first())
    }

    @Test
    fun testStoppingDropsTheChangesNotSentAndTakesTheServersPullListBack() = runTest(dispatcher) {
        // Given
        val history = InMemoryAsyncTaskHistoryRepository { 0L }
        val repo = OfflineFirstPullListRepository(apiClient, store, backgroundScope, history).also { runCurrent() }
        repo.addToPullList(dc)
        offline = true
        repo.addToPullList(sagaRun)
        offline = false

        // When
        repo.observeTasks().first().single().stop()
        runCurrent()

        // Then
        assertEquals(listOf<PullListEntry>(dc), repo.observePullList().first())
        assertEquals(1, sentChanges.size)
        assertEquals(emptyList(), repo.observeTasks().first())
        assertEquals(listOf(AsyncTaskOutcome.STOPPED), history.observeFinishedTasks().first().map { it.outcome })
    }

    @Test
    fun testChangesBeingSentShowAsRunning() = runTest(dispatcher) {
        // Given
        val repo = repository()
        gate = CompletableDeferred()

        // When
        val adding = async { repo.addToPullList(dc) }
        runCurrent()

        // Then
        assertEquals(AsyncTaskStatus.RUNNING, repo.observeTasks().first().single().summary.status)
        gate?.complete(Unit)
        adding.await()
    }
}
