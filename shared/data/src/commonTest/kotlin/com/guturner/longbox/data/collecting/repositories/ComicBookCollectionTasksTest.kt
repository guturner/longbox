package com.guturner.longbox.data.collecting.repositories

import com.guturner.longbox.contract.collecting.dtos.CatalogLookupRequest
import com.guturner.longbox.contract.collecting.dtos.CollectionResponse
import com.guturner.longbox.contract.collecting.dtos.ComicBookCollectionEntryDto
import com.guturner.longbox.contract.collecting.mappers.ComicBookMapper
import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.scanning.dtos.ScanRequest
import com.guturner.longbox.data.Fixtures
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.data.common.stores.InMemoryKeyValueStore
import com.guturner.longbox.data.tasking.repositories.InMemoryAsyncTaskHistoryRepository
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.tasking.constants.AsyncTaskKind
import com.guturner.longbox.domain.tasking.constants.AsyncTaskOutcome
import com.guturner.longbox.domain.tasking.constants.AsyncTaskStatus
import com.guturner.longbox.domain.tasking.entities.AsyncTask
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** FEAT-52: scans, removals, lookups and the sync itself as tasks to pause, resume and stop. */
@OptIn(ExperimentalCoroutinesApi::class)
class ComicBookCollectionTasksTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    /** The server's library, by entry id. */
    private val library = mutableMapOf<String, ComicBookCollectionEntryDto>()
    private var isOnline = true

    /** Barcodes and removed ids the server was sent, in order, and lookups controlled. */
    private val received = mutableListOf<String>()
    private var libraryFetches = 0

    /** Barcodes the server answers with an error instead of taking. */
    private val refusals = mutableMapOf<String, HttpStatusCode>()

    /** When set, the server can't list the library, though it still takes changes. */
    private var libraryFailure: HttpStatusCode? = null

    /** When set, the server waits for it before answering a scan. */
    private var scanGate: CompletableDeferred<Unit>? = null

    private val store = InMemoryKeyValueStore()
    private val history = InMemoryAsyncTaskHistoryRepository { 0L }
    private val dispatcher = StandardTestDispatcher(TestCoroutineScheduler())
    private val engine = MockEngine(
        MockEngineConfig().apply {
            dispatcher = this@ComicBookCollectionTasksTest.dispatcher
            addHandler { request -> server(request) }
        },
    )

    private val batman = ComicBookBarcode("759606095582", "00111")
    private val superman = ComicBookBarcode("761941385495", "00211")

    private fun TestScope.repository() = OfflineFirstComicBookCollectionRepository(
        LongboxApiClient(engine, "http://longbox.test", SessionTransport.CookieSession),
        store,
        backgroundScope,
        history,
    ) { 0L }.also { runCurrent() }

    private suspend fun OfflineFirstComicBookCollectionRepository.tasks() = observeTasks().first()

    private suspend fun OfflineFirstComicBookCollectionRepository.task(
        kind: AsyncTaskKind,
        subject: String? = null,
    ): AsyncTask = tasks().first { it.summary.kind == kind && (subject == null || it.summary.subject == subject) }

    private suspend fun finished() = history.observeFinishedTasks().first().filter { it.task.kind != AsyncTaskKind.SYNC_LIBRARY }
        .map { "${it.task.kind} ${it.task.subject} ${it.outcome}" }

    @Test
    fun testAPausedScanWaitsWhileTheRestAreSentAndGoesOnceResumed() = runTest(dispatcher) {
        // Given: two scans queued away from home, the first paused
        isOnline = false
        val repo = repository()
        repo.queueComicBookScan(batman)
        repo.queueComicBookScan(superman)
        assertEquals(listOf(AsyncTaskKind.SYNC_LIBRARY, AsyncTaskKind.ADD_SCAN, AsyncTaskKind.ADD_SCAN), repo.tasks().map { it.summary.kind })
        repo.task(AsyncTaskKind.ADD_SCAN, "759606095582 00111").pause()

        // When: home again
        isOnline = true
        repo.syncNow()

        // Then
        assertEquals(listOf(superman.fullBarcode), received)
        assertEquals(1, repo.state.value.pausedChanges)
        assertEquals(AsyncTaskStatus.PAUSED, repo.task(AsyncTaskKind.ADD_SCAN).summary.status)
        assertEquals(listOf("ADD_SCAN 761941385495 00211 DONE"), finished())

        // When
        repo.task(AsyncTaskKind.ADD_SCAN).resume()
        runCurrent()

        // Then
        assertEquals(listOf(superman.fullBarcode, batman.fullBarcode), received)
        assertEquals(0, repo.state.value.pendingChanges)
    }

    @Test
    fun testAPausedScanIsStillPausedAfterARestart() = runTest(dispatcher) {
        // Given
        isOnline = false
        val before = repository()
        before.queueComicBookScan(batman)
        before.task(AsyncTaskKind.ADD_SCAN).pause()

        // When
        isOnline = true
        val restarted = repository()
        restarted.syncNow()

        // Then
        assertEquals(emptyList(), received)
        assertEquals(AsyncTaskStatus.PAUSED, restarted.task(AsyncTaskKind.ADD_SCAN).summary.status)
    }

    @Test
    fun testAStoppedScanIsNeverSentAndAStoppedRemovalPutsTheComicBack() = runTest(dispatcher) {
        // Given
        library["s"] = entry("s", superman.fullBarcode).copy(state = "IN_STACK", comicBook = ComicBookMapper.asComicBookDto(Fixtures.makeDcComicBook()))
        val repo = repository()
        isOnline = false
        repo.queueComicBookScan(batman)
        repo.removeComicBookCollectionEntry(ComicBookCollectionEntryId("s"))
        assertEquals(1, repo.observeComicBookCollectionEntries().first().size)

        // When
        repo.task(AsyncTaskKind.ADD_SCAN).stop()
        repo.task(AsyncTaskKind.REMOVE_COMIC, "Superman #1").stop()
        isOnline = true
        repo.syncNow()

        // Then
        assertEquals(emptyList(), received)
        assertEquals(listOf("s"), repo.observeComicBookCollectionEntries().first().map { it.id.value })
        assertEquals(listOf("REMOVE_COMIC Superman #1 STOPPED", "ADD_SCAN 759606095582 00111 STOPPED"), finished())
    }

    @Test
    fun testAScanTheServerIsTakingIsTooLateToStop() = runTest(dispatcher) {
        // Given
        val gate = CompletableDeferred<Unit>().also { scanGate = it }
        val repo = repository()
        repo.queueComicBookScan(batman)
        runCurrent()

        // When
        val scan = repo.task(AsyncTaskKind.ADD_SCAN)
        val stopped = scan.stop()

        // Then
        assertEquals(AsyncTaskStatus.RUNNING, scan.summary.status)
        assertFalse(scan.summary.canStop)
        assertIs<ApplicationError.InvalidInput>(assertIs<Result.Failure>(stopped).error)

        // When
        gate.complete(Unit)
        runCurrent()

        // Then
        assertEquals(1, repo.observeComicBookCollectionEntries().first().size)
        assertEquals(0, repo.state.value.pendingChanges)
    }

    @Test
    fun testPausingTheSyncPartWaySendsNoMoreAndFetchesNothingUntilResumed() = runTest(dispatcher) {
        // Given: the first of two scans is on its way
        isOnline = false
        val repo = repository()
        repo.queueComicBookScan(batman)
        repo.queueComicBookScan(superman)
        runCurrent()
        isOnline = true
        val gate = CompletableDeferred<Unit>().also { scanGate = it }
        val syncing = async { repo.syncNow() }
        runCurrent()

        // When
        repo.task(AsyncTaskKind.SYNC_LIBRARY).pause()
        gate.complete(Unit)

        // Then: nothing more goes by itself, or when asked for
        assertEquals(Result.Success(Unit), syncing.await())
        advanceTimeBy(120_000)
        assertEquals(Result.Success(Unit), repo.refreshComicBookCollection())
        assertEquals(listOf(batman.fullBarcode), received)
        assertEquals(0, libraryFetches)
        assertTrue(repo.state.value.isPaused)
        assertFalse(repo.task(AsyncTaskKind.SYNC_LIBRARY).summary.canStop)

        // When
        repo.task(AsyncTaskKind.SYNC_LIBRARY).resume()
        runCurrent()

        // Then: both arrive, once each
        assertFalse(repo.state.value.isPaused)
        assertEquals(setOf(batman.fullBarcode, superman.fullBarcode), library.values.map { it.scannedBarcode }.toSet())
        assertEquals(2, library.size)
        assertEquals(0, repo.state.value.pendingChanges)
    }

    @Test
    fun testAStoppedSyncStaysStoppedUntilSomethingAsksForOne() = runTest(dispatcher) {
        // Given
        val gate = CompletableDeferred<Unit>().also { scanGate = it }
        val repo = repository()
        repo.queueComicBookScan(batman)
        runCurrent()
        val waiting = async { repo.syncNow() }
        runCurrent()

        // When
        repo.task(AsyncTaskKind.SYNC_LIBRARY).stop()
        gate.complete(Unit)
        val fetchesBefore = libraryFetches
        advanceTimeBy(120_000)

        // Then: neither the one asked for before it, nor the usual ones, start
        assertEquals(Result.Success(Unit), waiting.await())
        assertEquals(fetchesBefore, libraryFetches)
        assertFalse(repo.state.value.isSyncing)
        assertEquals(1, repo.state.value.pendingChanges)

        // When
        repo.syncNow()

        // Then
        assertEquals(0, repo.state.value.pendingChanges)
        assertEquals(1, library.size)
    }

    @Test
    fun testALookupIsPausedResumedAndStoppedOnTheServer() = runTest(dispatcher) {
        // Given
        library["b"] = entry("b", batman.fullBarcode)
        val repo = repository()
        val lookup = suspend { repo.task(AsyncTaskKind.LOOK_UP_COMIC, "759606095582 00111") }

        // When / Then
        lookup().pause()
        assertEquals(AsyncTaskStatus.PAUSED, lookup().summary.status)
        assertTrue(repo.observeComicBookCollectionEntries().first().single().isLookupPaused)

        lookup().resume()
        assertEquals(AsyncTaskStatus.WAITING, lookup().summary.status)

        lookup().stop()
        assertEquals(emptyList(), repo.tasks())
        assertEquals(listOf("PAUSE", "RESUME", "STOP"), received)
        assertEquals(listOf("LOOK_UP_COMIC 759606095582 00111 STOPPED"), finished())
    }

    @Test
    fun testALookupCantBeControlledAwayFromTheServer() = runTest(dispatcher) {
        // Given
        library["b"] = entry("b", batman.fullBarcode)
        val repo = repository()
        isOnline = false

        // When
        val paused = repo.task(AsyncTaskKind.LOOK_UP_COMIC).pause()

        // Then
        assertEquals(Result.Failure(ApplicationError.Offline), paused)
        assertEquals(AsyncTaskStatus.WAITING, repo.task(AsyncTaskKind.LOOK_UP_COMIC).summary.status)
    }

    @Test
    fun testAFinishedLookupIsNamedForItsComicOrMarkedNotFound() = runTest(dispatcher) {
        // Given
        library["b"] = entry("b", batman.fullBarcode)
        library["s"] = entry("s", superman.fullBarcode)
        val repo = repository()

        // When
        library["b"] = library.getValue("b").copy(state = "IN_STACK", comicBook = ComicBookMapper.asComicBookDto(Fixtures.makeBatmanComicBook()))
        library["s"] = library.getValue("s").copy(state = "LOOKUP_FAILED")
        repo.syncNow()

        // Then
        assertEquals(setOf("LOOK_UP_COMIC Batman #1 DONE", "LOOK_UP_COMIC 761941385495 00211 FAILED"), finished().toSet())
        assertEquals(emptyList(), repo.tasks())
    }

    private fun entry(
        id: String,
        barcode: String,
    ) = ComicBookCollectionEntryDto(id = id, scannedBarcode = barcode, state = "PENDING", addedAtEpochMillis = 0)

    private suspend fun MockRequestHandleScope.server(request: HttpRequestData): HttpResponseData {
        if (!isOnline) throw IllegalStateException("No route to host")
        val path = request.url.encodedPath
        fun body() = (request.body as TextContent).text
        fun answer(entry: ComicBookCollectionEntryDto) =
            respond(json.encodeToString(ComicBookCollectionEntryDto.serializer(), entry), HttpStatusCode.OK, jsonHeaders)
        return when {
            path == "/healthz" -> respond("ok", HttpStatusCode.OK)

            path == "$API_V1/collection/scans" -> {
                val scan = json.decodeFromString(ScanRequest.serializer(), body())
                val barcode = scan.code + scan.addOn.orEmpty()
                if (barcode !in received) received += barcode
                scanGate?.await()
                refusals[barcode]?.let { return respond("", it) }
                answer(library.getOrPut(scan.clientMutationId!!) { entry(scan.clientMutationId!!, barcode) })
            }

            path.endsWith("/lookup") -> {
                val action = json.decodeFromString(CatalogLookupRequest.serializer(), body()).action
                received += action
                val id = path.removeSuffix("/lookup").substringAfterLast('/')
                val changed = library.getValue(id).copy(lookupPaused = action == "PAUSE", state = if (action == "STOP") "LOOKUP_FAILED" else "PENDING")
                library[id] = changed
                answer(changed)
            }

            request.method == HttpMethod.Delete -> {
                received += path.substringAfterLast('/')
                library.remove(path.substringAfterLast('/'))
                respond("", HttpStatusCode.NoContent)
            }

            else -> {
                libraryFetches++
                libraryFailure?.let { return respond("", it) }
                respond(json.encodeToString(CollectionResponse.serializer(), CollectionResponse(library.values.toList())), HttpStatusCode.OK, jsonHeaders)
            }
        }
    }

    @Test
    fun testAChangeTheServerWillNeverTakeIsDroppedSoTheRestGoOn() = runTest(dispatcher) {
        // Given
        val repo = repository()
        isOnline = false
        repo.queueComicBookScan(batman)
        repo.queueComicBookScan(superman)
        refusals[batman.fullBarcode] = HttpStatusCode.BadRequest

        // When
        isOnline = true
        val synced = repo.syncNow()

        // Then
        assertEquals(Result.Success(Unit), synced)
        assertEquals(0, repo.state.value.pendingChanges)
        assertEquals(listOf(superman.fullBarcode), repo.observeComicBookCollectionEntries().first().map { it.scannedBarcode })
        assertEquals(setOf("ADD_SCAN 759606095582 00111 FAILED", "ADD_SCAN 761941385495 00211 DONE"), finished().toSet())
    }

    @Test
    fun testAChangeTheServerCantTakeRightNowHoldsTheRestInOrder() = runTest(dispatcher) {
        // Given
        val repo = repository()
        isOnline = false
        repo.queueComicBookScan(batman)
        repo.queueComicBookScan(superman)
        refusals[batman.fullBarcode] = HttpStatusCode.ServiceUnavailable

        // When
        isOnline = true
        val stopped = repo.syncNow()

        // Then: nothing lost, nothing sent out of order
        assertEquals(Result.Failure(ApplicationError.Offline), stopped)
        assertEquals(listOf(batman.fullBarcode), received)
        assertEquals(2, repo.state.value.pendingChanges)

        // When: the server is well again
        refusals.clear()
        repo.syncNow()

        // Then
        assertEquals(0, repo.state.value.pendingChanges)
        assertEquals(2, repo.observeComicBookCollectionEntries().first().size)
    }

    @Test
    fun testARemovalSentBeforeTheLibraryCouldBeFetchedStaysRemoved() = runTest(dispatcher) {
        // Given
        library["s"] = entry("s", superman.fullBarcode)
        val repo = repository()
        libraryFailure = HttpStatusCode.InternalServerError

        // When
        repo.removeComicBookCollectionEntry(ComicBookCollectionEntryId("s"))
        val synced = repo.syncNow()

        // Then: not sent again, and not back on screen
        assertIs<Result.Failure>(synced)
        assertEquals(0, repo.state.value.pendingChanges)
        assertEquals(emptyList(), repo.observeComicBookCollectionEntries().first())
    }

    @Test
    fun testScanningAnIssuesAddOnReplacesTheScanWithoutIt() = runTest(dispatcher) {
        // Given: a first read that missed the add-on, still on the device
        val repo = repository()
        isOnline = false
        repo.queueComicBookScan(ComicBookBarcode(batman.upc, null))

        // When
        repo.queueComicBookScan(batman)
        isOnline = true
        repo.syncNow()

        // Then
        assertEquals(listOf(batman.fullBarcode), received)
    }
}
