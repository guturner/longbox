package com.guturner.longbox.data.session.repositories

import com.guturner.longbox.data.common.constants.LocalStoreKeys
import com.guturner.longbox.data.common.entities.StoredTokens
import com.guturner.longbox.data.common.stores.InMemoryKeyValueStore
import com.guturner.longbox.data.common.stores.TokenStore
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.session.entities.LongboxServer
import com.guturner.longbox.domain.session.entities.ServerAddress
import com.guturner.longbox.domain.session.entities.ServerConnection
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KeyValueStoreServerConnectionRepositoryTest {
    private val store = InMemoryKeyValueStore()
    private val requests = mutableListOf<HttpRequestData>()

    /** What's at the address: a status and a body, or null for nothing at all. */
    private var answer: Pair<HttpStatusCode, String>? = HttpStatusCode.OK to """{"serverId":"mine","signInReady":true}"""

    private val tokens = object : TokenStore {
        var kept: StoredTokens? = StoredTokens("access", "refresh")

        override suspend fun load() = kept
        override suspend fun save(tokens: StoredTokens) {
            kept = tokens
        }
        override suspend fun clear() {
            kept = null
        }
    }

    private val engine = MockEngine { request ->
        requests += request
        val (status, body) = checkNotNull(answer) { "No route to host" }
        val type = if (body.startsWith("<")) "text/html" else "application/json"
        respond(body, status, headersOf(HttpHeaders.ContentType, type))
    }
    private var stopped = 0

    private fun device() = KeyValueStoreServerConnectionRepository(engine, store, tokens, stopUsingServer = { stopped++ })

    private fun addressOf(url: String) = assertIs<Result.Success<ServerAddress>>(ServerAddress.parse(url)).value

    private val nas = addressOf("https://nas.example.ts.net")

    @Test
    fun testTheServerIsRememberedForNextTime() = runTest {
        // Given
        device().connect(LongboxServer(nas, "mine"))

        // When: the app starts again, built for another server or for none
        val restarted = device().apply { load(preset = "https://preset.example") }

        // Then
        assertEquals(ServerConnection(nas, "mine"), restarted.connection.value)
    }

    @Test
    fun testAFreshInstallHasNoServerUnlessTheBuildCameWithOne() = runTest {
        // Then
        assertNull(device().apply { load(preset = null) }.connection.value)
        assertNull(device().apply { load(preset = "not an address") }.connection.value)
        assertEquals(ServerConnection(nas, null), device().apply { load(preset = "https://nas.example.ts.net") }.connection.value)
        assertEquals(emptyList(), requests, "it's used without asking it anything, as it may be out of reach")
    }

    @Test
    fun testASettingThatCannotBeReadCountsAsNone() = runTest {
        // Given
        store.write(LocalStoreKeys.SERVER_CONNECTION, "{")

        // Then
        assertNull(device().apply { load(preset = null) }.connection.value)
    }

    @Test
    fun testAServerIsAskedWhichOneItIsAndToldNothing() = runTest {
        // When
        val found = device().findServer(nas)

        // Then
        assertEquals(Result.Success(LongboxServer(nas, "mine")), found)
        assertEquals("https://nas.example.ts.net/api/v1/server", requests.single().url.toString())
        assertNull(requests.single().headers[HttpHeaders.Authorization], "the session belongs to the server in use, which this may not be")
    }

    @Test
    fun testWhatIsNotAnUpToDateLongboxServerIsSaidToBeSo() = runTest {
        // Then: a server from before FIX-103 sends its web page, and others whatever they like
        for (other in listOf(HttpStatusCode.OK to "<!doctype html>", HttpStatusCode.NotFound to "", HttpStatusCode.OK to """{"hello":1}""")) {
            answer = other
            val error = assertIs<Result.Failure>(device().findServer(nas)).error
            assertTrue("update the server" in assertIs<ApplicationError.InvalidInput>(error).message, "$other")
        }

        // Then: nothing there at all is another matter
        answer = null
        assertEquals(Result.Failure(ApplicationError.Offline), device().findServer(nas))
    }

    @Test
    fun testANewAddressKeepsWhatIsOnTheDevice() = runTest {
        // Given
        store.write(LocalStoreKeys.OUTBOX, "a scan")

        // When
        device().connect(LongboxServer(nas, "mine"))

        // Then
        assertEquals("a scan", store.read(LocalStoreKeys.OUTBOX))
        assertEquals(StoredTokens("access", "refresh"), tokens.kept)
        assertEquals(0, stopped)
    }

    @Test
    fun testADifferentServerGetsNothingOfTheLastOnes() = runTest {
        // Given
        (LocalStoreKeys.OF_THE_SERVER + LocalStoreKeys.THEME_MODE).forEach { store.write(it, "from the last server") }

        // When
        device().startOverWith(LongboxServer(nas, "theirs"))

        // Then: only how the device likes to look is left
        assertEquals(emptyList(), LocalStoreKeys.OF_THE_SERVER.filter { store.read(it) != null })
        assertNull(tokens.kept)
        assertEquals("from the last server", store.read(LocalStoreKeys.THEME_MODE))
        assertEquals(1, stopped, "the last server's background work could write it all back")
    }
}
