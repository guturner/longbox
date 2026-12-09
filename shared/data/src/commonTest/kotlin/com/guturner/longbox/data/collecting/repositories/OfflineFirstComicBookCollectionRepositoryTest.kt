package com.guturner.longbox.data.collecting.repositories

import com.guturner.longbox.contract.collecting.dtos.CollectionResponse
import com.guturner.longbox.contract.collecting.dtos.ComicBookCollectionEntryDto
import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.data.common.stores.InMemoryKeyValueStore
import com.guturner.longbox.data.common.stores.KeyValueStore
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.scanning.results.ComicBookBarcodeParseResult
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** How scans queued into a container leave the outbox once the server has filed them. */
class OfflineFirstComicBookCollectionRepositoryTest {

    private val scope = TestScope(UnconfinedTestDispatcher())
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    /** Where the server filed the scan, as the next library fetch reports it; null for unfiled. */
    private var serverContainerId: String? = null
    private var scansPosted = 0

    private val engine = MockEngine { request -> server(request) }

    private fun newRepo() = OfflineFirstComicBookCollectionRepository(
        LongboxApiClient(engine, "http://longbox.test", SessionTransport.CookieSession),
        InMemoryKeyValueStore(),
        scope,
    ) { 0L }

    private val barcode: ComicBookBarcode = assertIs<ComicBookBarcodeParseResult.Valid>(ComicBookBarcode.parse("759606095582", "00111")).barcode

    @Test
    fun testScanFiledInItsBoxLeavesTheOutbox() = runTest {
        // Given
        serverContainerId = "box"
        val repo = newRepo()

        // When
        repo.queueComicBookScan(barcode, ContainerId("box"))
        repo.syncNow()

        // Then
        assertEquals(0, repo.state.value.pendingChanges)
        assertEquals(listOf(ContainerId("box")), repo.observeComicBookCollectionEntries().first().map { it.containerId })
    }

    @Test
    fun testScanFiledInOverflowLeavesTheOutbox() = runTest {
        // Given: the box filled up before the scan reached the server, so it went to Overflow (FIX-72)
        serverContainerId = "overflow"
        val repo = newRepo()

        // When
        repo.queueComicBookScan(barcode, ContainerId("box"))
        repo.syncNow()

        // Then: done, not re-sent forever, and shown once where it really is
        assertEquals(0, repo.state.value.pendingChanges)
        val entries = repo.observeComicBookCollectionEntries().first()
        assertEquals(listOf(ContainerId("overflow")), entries.map { it.containerId })
        assertEquals(1, entries.single().copyCount)
        assertIs<Result.Success<Unit>>(repo.syncNow())
    }

    @Test
    fun testScanTheServerHasntFiledStaysQueued() = runTest {
        // Given
        serverContainerId = null
        val repo = newRepo()

        // When
        repo.queueComicBookScan(barcode, ContainerId("box"))
        repo.syncNow()

        // Then: kept, so it shows in its box until the server confirms
        assertEquals(1, repo.state.value.pendingChanges)
    }

    @Test
    fun testEmitsNothingUntilTheDevicesCopyIsRead() = runTest {
        // Given: reading the device's copy is slow, as on a cold start for the status bar's Remove All (FEAT-39)
        val gate = CompletableDeferred<Unit>()
        val store = object : KeyValueStore by InMemoryKeyValueStore() {
            override suspend fun read(key: String): String? {
                gate.await()
                return null
            }
        }
        val repo = OfflineFirstComicBookCollectionRepository(
            LongboxApiClient(engine, "http://longbox.test", SessionTransport.CookieSession),
            store,
            scope,
        ) { 0L }
        val seen = mutableListOf<List<ComicBookCollectionEntry>>()
        scope.launch { repo.observeComicBookCollectionEntries().collect { seen += it } }

        // Then: no empty list that would read as "nothing in the collection"
        assertTrue(seen.isEmpty())

        // When
        gate.complete(Unit)

        // Then
        assertEquals(listOf(emptyList()), seen.take(1))
        scope.coroutineContext.cancelChildren()
    }

    private fun MockRequestHandleScope.server(request: HttpRequestData): HttpResponseData {
        val path = request.url.encodedPath
        return when {
            path == "/healthz" -> respond("ok", HttpStatusCode.OK)

            request.method == HttpMethod.Post && path == "$API_V1/collection/scans" -> {
                scansPosted++
                respond(json.encodeToString(ComicBookCollectionEntryDto.serializer(), entry()), HttpStatusCode.Created, jsonHeaders)
            }

            request.method == HttpMethod.Get && path == "$API_V1/collection" -> {
                val entries = if (scansPosted > 0) listOf(entry()) else emptyList()
                respond(json.encodeToString(CollectionResponse.serializer(), CollectionResponse(entries)), HttpStatusCode.OK, jsonHeaders)
            }

            else -> respond("", HttpStatusCode.NotFound)
        }
    }

    private fun entry() = ComicBookCollectionEntryDto(
        id = "server-1",
        scannedBarcode = barcode.fullBarcode,
        state = "PENDING",
        addedAtEpochMillis = 0,
        containerId = serverContainerId,
    )
}
