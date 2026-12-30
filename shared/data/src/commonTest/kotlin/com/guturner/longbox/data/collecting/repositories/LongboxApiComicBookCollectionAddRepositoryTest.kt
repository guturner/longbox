package com.guturner.longbox.data.collecting.repositories

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ContainerId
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
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull

class LongboxApiComicBookCollectionAddRepositoryTest {

    /** Every request the apps sent, with its body, in order. */
    private val requests = mutableListOf<Pair<HttpRequestData, String>>()

    /** When set, the server answers every request with this status. */
    private var failure: HttpStatusCode? = null

    private val apiClient = LongboxApiClient(MockEngine { request -> server(request) }, "http://longbox.test", SessionTransport.CookieSession)

    private val collection = RefreshCountingCollection()

    private val adds = LongboxApiComicBookCollectionAddRepository(apiClient, collection)

    private suspend fun MockRequestHandleScope.server(request: HttpRequestData): HttpResponseData {
        requests += request to request.body.toByteArray().decodeToString()
        failure?.let { return respond("", it) }
        return respond(ENTRY_JSON, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
    }

    /** The change's id in the [n]th request. */
    private fun mutationId(n: Int) = assertNotNull(Regex(""""clientMutationId":"([^"]+)"""").find(requests[n].second)).groupValues[1]

    @Test
    fun testAddSendsTheComicAndItsBoxAndRefreshesTheCollection() = runTest {
        // When
        val result = adds.addComicBook(ComicBookId(42), ContainerId("box"))

        // Then
        assertEquals(Result.Success(Unit), result)
        val (request, body) = requests.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("$API_V1/collection/comics", request.url.encodedPath)
        assertEquals("""{"comicId":42,"clientMutationId":"${mutationId(0)}","targetContainerId":"box"}""", body)
        assertEquals(1, collection.refreshes)
    }

    @Test
    fun testTryingAgainAfterAFailureCantAddTwoCopies() = runTest {
        // Given: the server may have added it, its answer lost
        failure = HttpStatusCode.BadGateway
        assertIs<Result.Failure>(adds.addComicBook(ComicBookId(42)))
        assertEquals(0, collection.refreshes)

        // When: tried again, then added once more on purpose
        failure = null
        adds.addComicBook(ComicBookId(42))
        adds.addComicBook(ComicBookId(42))

        // Then: the same change the second time, a new one the third
        assertEquals(mutationId(0), mutationId(1))
        assertNotEquals(mutationId(1), mutationId(2))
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
        const val ENTRY_JSON = """{"id":"e1","scannedCode":"","status":"IN_STACK","addedAtEpochMillis":1}"""
    }
}
