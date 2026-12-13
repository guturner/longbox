package com.guturner.longbox.data.collecting.repositories

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.Result
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class LongboxApiComicBookCollectionLinkRepositoryTest {

    /** Every request the apps sent, with its body, in order. */
    private val requests = mutableListOf<Pair<HttpRequestData, String>>()

    /** When set, the server answers every request with this status. */
    private var failure: HttpStatusCode? = null

    private val apiClient = LongboxApiClient(MockEngine { request -> server(request) }, "http://longbox.test", SessionTransport.CookieSession)

    private val collection = RefreshCountingCollection()

    private val links = LongboxApiComicBookCollectionLinkRepository(apiClient, collection)

    private suspend fun MockRequestHandleScope.server(request: HttpRequestData): HttpResponseData {
        requests += request to request.body.toByteArray().decodeToString()
        failure?.let { return respond("", it) }
        return respond(ENTRY_JSON, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
    }

    @Test
    fun testLinkSendsTheComicAndRefreshesTheCollection() = runTest {
        // When
        val result = links.linkComicBookCollectionEntry(ComicBookCollectionEntryId("e1"), ComicBookId(42))

        // Then
        assertEquals(Result.Success(Unit), result)
        val (request, body) = requests.single()
        assertEquals(HttpMethod.Put, request.method)
        assertEquals("$API_V1/collection/e1/link", request.url.encodedPath)
        assertEquals("""{"comicId":42}""", body)
        assertEquals(1, collection.refreshes)
    }

    @Test
    fun testUnlinkDeletesTheLinkAndRefreshesTheCollection() = runTest {
        // When
        val result = links.unlinkComicBookCollectionEntry(ComicBookCollectionEntryId("e1"))

        // Then
        assertEquals(Result.Success(Unit), result)
        val (request, _) = requests.single()
        assertEquals(HttpMethod.Delete, request.method)
        assertEquals("$API_V1/collection/e1/link", request.url.encodedPath)
        assertEquals(1, collection.refreshes)
    }

    @Test
    fun testAFailedLinkIsReturnedWithoutARefresh() = runTest {
        // Given
        failure = HttpStatusCode.NotFound

        // When
        val linked = links.linkComicBookCollectionEntry(ComicBookCollectionEntryId("e1"), ComicBookId(42))
        val unlinked = links.unlinkComicBookCollectionEntry(ComicBookCollectionEntryId("e1"))

        // Then
        assertIs<Result.Failure>(linked)
        assertIs<Result.Failure>(unlinked)
        assertEquals(0, collection.refreshes)
    }

    /** Counts refreshes; nothing else is used. */
    private class RefreshCountingCollection : ComicBookCollectionRepository {
        var refreshes = 0

        override fun observeComicBookCollectionEntries(): Flow<List<ComicBookCollectionEntry>> = emptyFlow()

        override suspend fun refreshComicBookCollection(): Result<Unit> {
            refreshes++
            return Result.Success(Unit)
        }

        override suspend fun removeComicBookCollectionEntry(id: ComicBookCollectionEntryId): Result<Unit> = Result.Success(Unit)
    }

    private companion object {
        const val ENTRY_JSON = """{"id":"e1","scannedBarcode":"761941341829","state":"IN_STACK","addedAtEpochMillis":1,"linkedByHand":true}"""
    }
}
