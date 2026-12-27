package com.guturner.longbox.data.session.repositories

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.data.common.entities.StoredTokens
import com.guturner.longbox.data.common.stores.TokenStore
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.client.request.takeFrom
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.http.takeFrom
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Signing in and staying signed in, on a phone or desktop that keeps tokens and in a browser that has cookies. */
class LongboxApiSessionRepositoryTest {

    /** The access tokens the server takes; an expired or revoked one isn't here. */
    private val liveTokens = mutableSetOf<String>()

    /** The refresh token the server takes, once. */
    private var refreshToken: String? = null
    private var isOnline = true

    /** What the server answers a sign-in with. */
    private var signInStatus = HttpStatusCode.OK
    private val signIns = mutableListOf<String>()

    private val tokens = object : TokenStore {
        var kept: StoredTokens? = null

        override suspend fun load(): StoredTokens? = kept
        override suspend fun save(tokens: StoredTokens) {
            kept = tokens
        }
        override suspend fun clear() {
            kept = null
        }
    }

    private fun device(transport: SessionTransport = SessionTransport.Bearer(tokens)): Pair<LongboxApiClient, LongboxApiSessionRepository> {
        val client = LongboxApiClient(MockEngine { request -> server(request) }, "http://longbox.test", transport)
        return client to LongboxApiSessionRepository(client, transport)
    }

    private suspend fun MockRequestHandleScope.server(request: HttpRequestData): HttpResponseData {
        check(isOnline) { "No route to host" }
        val bearer = request.headers[HttpHeaders.Authorization]?.removePrefix("Bearer ")
        return when (request.url.encodedPath) {
            "$API_V1/auth/google" -> {
                signIns += request.body.toByteArray().decodeToString()
                if (signInStatus == HttpStatusCode.OK) newTokens() else respond("", signInStatus)
            }

            "$API_V1/auth/refresh" -> {
                val isGood = refreshToken != null && refreshToken!! in request.body.toByteArray().decodeToString()
                if (isGood) newTokens() else respond("", HttpStatusCode.Unauthorized)
            }

            "$API_V1/auth/logout" -> {
                liveTokens.clear()
                refreshToken = null
                respond("", HttpStatusCode.NoContent)
            }

            else -> respond("", if (bearer in liveTokens) HttpStatusCode.OK else HttpStatusCode.Unauthorized, headersOf(HttpHeaders.WWWAuthenticate, "Bearer"))
        }
    }

    private var issued = 0

    private fun MockRequestHandleScope.newTokens(): HttpResponseData {
        issued++
        liveTokens += "access-$issued"
        refreshToken = "refresh-$issued"
        val body = """{"accessToken":"access-$issued","refreshToken":"refresh-$issued","accessTokenExpiresInSeconds":900}"""
        return respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
    }

    @Test
    fun testSigningInKeepsTheSessionForNextTime() = runTest {
        // Given
        val (_, session) = device()

        // When
        val result = session.signInWithGoogle("google-token")

        // Then
        assertEquals(Result.Success(Unit), result)
        assertTrue(session.isSignedIn.value)
        assertEquals(StoredTokens("access-1", "refresh-1"), tokens.kept)
        assertTrue("native" in signIns.single())

        // When: the app starts again
        val (_, restarted) = device()

        // Then
        assertTrue(restarted.restoreSession())
        assertTrue(restarted.isSignedIn.value)
    }

    @Test
    fun testARefusedSignInSaysWhyAndKeepsNothing() = runTest {
        // Given
        val (_, session) = device()

        // When / Then: an account off the allow-list, a server in trouble, and no server at all
        signInStatus = HttpStatusCode.Forbidden
        assertEquals(Result.Failure(ApplicationError.Unauthorized), session.signInWithGoogle("google-token"))
        signInStatus = HttpStatusCode.InternalServerError
        assertEquals(Result.Failure(ApplicationError.Unexpected("Sign-in failed")), session.signInWithGoogle("google-token"))
        isOnline = false
        assertEquals(Result.Failure(ApplicationError.Offline), session.signInWithGoogle("google-token"))

        // Then
        assertFalse(session.isSignedIn.value)
        assertNull(tokens.kept)
    }

    @Test
    fun testWithNoSignalAKnownDeviceIsStillSignedInAndANewOneIsNot() = runTest {
        // Given
        isOnline = false

        // Then: nothing kept, so nothing to go by
        assertFalse(device().second.restoreSession())

        // Then: signed in before, so the app runs from what it has
        tokens.kept = StoredTokens("access-1", "refresh-1")
        assertTrue(device().second.restoreSession())
    }

    @Test
    fun testAnExpiredAccessTokenIsRefreshedWithoutAskingTheUser() = runTest {
        // Given
        tokens.kept = StoredTokens("expired", "refresh-0")
        refreshToken = "refresh-0"
        val (_, session) = device()

        // When
        val restored = session.restoreSession()

        // Then
        assertTrue(restored)
        assertEquals(StoredTokens("access-1", "refresh-1"), tokens.kept)
    }

    @Test
    fun testASessionTheServerEndedSignsTheDeviceOut() = runTest {
        // Given: signed in, then signed out everywhere from another device
        val (client, session) = device()
        session.signInWithGoogle("google-token")
        liveTokens.clear()
        refreshToken = null

        // When
        val result = client.send { url.takeFrom("$API_V1/collection") }

        // Then: back to the sign-in screen, and the dead tokens are gone
        assertEquals(Result.Failure(ApplicationError.Unauthorized), result)
        assertFalse(session.isSignedIn.value)
        assertNull(tokens.kept)
    }

    @Test
    fun testSigningOutForgetsTheSessionEvenWithNoSignal() = runTest {
        // Given
        val (_, session) = device()
        session.signInWithGoogle("google-token")
        isOnline = false

        // When
        session.signOut()

        // Then
        assertFalse(session.isSignedIn.value)
        assertNull(tokens.kept)
    }

    @Test
    fun testTheBrowsersSessionIsItsCookiesSoNoTokensAreKept() = runTest {
        // Given
        val (_, session) = device(SessionTransport.CookieSession)

        // When
        session.signInWithGoogle("google-token")

        // Then
        assertTrue("web" in signIns.single())
        assertTrue(session.isSignedIn.value)
        assertNull(tokens.kept)

        // When: opened again after the cookies went
        val (_, reopened) = device(SessionTransport.CookieSession)

        // Then
        assertFalse(reopened.restoreSession())
        session.signOut()
        assertFalse(session.isSignedIn.value)
    }
}
