package com.guturner.longbox.data.session.repositories

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.data.common.entities.StoredTokens
import com.guturner.longbox.data.common.stores.InMemoryKeyValueStore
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
import io.ktor.http.Url
import io.ktor.http.headersOf
import io.ktor.http.takeFrom
import io.ktor.util.sha256
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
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
    private var serverStatus = HttpStatusCode.OK
    private var serverInfo = """{"serverId":"mine","signInReady":true}"""
    private var serverInfoType = "application/json"
    private val store = InMemoryKeyValueStore()

    /** Has the user sign in, and brings back what the server says: a code, unless [answer] is something else. */
    private suspend fun LongboxApiSessionRepository.signIn(answer: String = "code=one-time-code"): Result<Unit> {
        val page = Url(assertIs<Result.Success<String>>(startSignIn("longbox://signed-in")).value)
        return finishSignIn("longbox://signed-in?$answer&state=${page.parameters["state"]}")
    }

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
        return client to LongboxApiSessionRepository(client, transport, store)
    }

    private suspend fun MockRequestHandleScope.server(request: HttpRequestData): HttpResponseData {
        check(isOnline) { "No route to host" }
        val bearer = request.headers[HttpHeaders.Authorization]?.removePrefix("Bearer ")
        return when (request.url.encodedPath) {
            "$API_V1/server" -> respond(serverInfo, serverStatus, headersOf(HttpHeaders.ContentType, serverInfoType))

            "$API_V1/auth/sign-in" -> {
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
        val result = session.signIn()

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

        // When / Then: an account off the allow-list, a user who backed out, and Google unsure
        assertEquals(Result.Failure(ApplicationError.Unauthorized), session.signIn("error=not_allowed"))
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Sign-in was cancelled.")), session.signIn("error=cancelled"))
        assertIs<ApplicationError.InvalidInput>(assertIs<Result.Failure>(session.signIn("error=failed")).error)
        assertEquals(emptyList(), signIns, "there was nothing to trade")

        // When / Then: a code the server won't take any more, and a connection lost while the browser was open
        signInStatus = HttpStatusCode.Unauthorized
        assertEquals(Result.Failure(ApplicationError.Unexpected("Sign-in failed")), session.signIn())
        val page = Url(assertIs<Result.Success<String>>(session.startSignIn("longbox://signed-in")).value)
        isOnline = false
        assertEquals(Result.Failure(ApplicationError.Offline), session.finishSignIn("longbox://signed-in?code=c&state=${page.parameters["state"]}"))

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
        session.signIn()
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
        session.signIn()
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
        session.signIn()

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

    @Test
    fun testTheServersPageGetsAChallengeAndOnlyTheTradeTheSecretBehindIt() = runTest {
        // Given
        val (_, session) = device()

        // When
        val page = Url(assertIs<Result.Success<String>>(session.startSignIn("http://127.0.0.1:51234/")).value)
        session.finishSignIn("http://127.0.0.1:51234/?code=one-time-code&state=${page.parameters["state"]}")

        // Then: PKCE (RFC 7636), with S256
        assertEquals("http://longbox.test$API_V1/auth/sign-in", page.toString().substringBefore('?'))
        assertEquals("http://127.0.0.1:51234/", page.parameters["return_to"])
        val trade = Json.parseToJsonElement(signIns.single()).jsonObject
        assertEquals("one-time-code", trade["code"]?.jsonPrimitive?.content)
        val verifier = trade.getValue("verifier").jsonPrimitive.content
        assertFalse(verifier in page.toString())
        assertEquals(page.parameters["challenge"], Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(sha256(verifier.encodeToByteArray())))
    }

    @Test
    fun testTheAppMayHaveBeenClosedWhileTheBrowserWasOpen() = runTest {
        // Given
        val page = Url(assertIs<Result.Success<String>>(device().second.startSignIn("longbox://signed-in")).value)

        // When: Android, or the browser itself, started the app afresh
        val (_, restarted) = device()
        val result = restarted.finishSignIn("longbox://signed-in?code=one-time-code&state=${page.parameters["state"]}")

        // Then
        assertEquals(Result.Success(Unit), result)
        assertTrue(restarted.isSignedIn.value)
    }

    @Test
    fun testALinkThatIsNotTheAnswerIsIgnoredAndTheRealOneStillWorks() = runTest {
        // Given
        val (_, session) = device()
        val page = Url(assertIs<Result.Success<String>>(session.startSignIn("longbox://signed-in")).value)
        val answer = "longbox://signed-in?code=one-time-code&state=${page.parameters["state"]}"

        // When / Then: anyone can make a link that opens the app
        for (forged in listOf("longbox://signed-in?code=theirs&state=guess", "longbox://signed-in?code=theirs", "longbox://signed-in")) {
            assertIs<Result.Failure>(session.finishSignIn(forged), forged)
        }
        assertEquals(emptyList(), signIns)
        assertEquals(Result.Success(Unit), session.finishSignIn(answer))

        // Then: and it works once
        assertIs<Result.Failure>(session.finishSignIn(answer))
        assertEquals(1, signIns.size)
    }

    @Test
    fun testAServerThatCannotSignAnyoneInSaysSoBeforeTheBrowserOpens() = runTest {
        // Given
        val (_, session) = device()
        suspend fun refusal() = assertIs<Result.Failure>(session.startSignIn("web")).error

        // Then: no Google client yet
        serverInfo = """{"serverId":"mine","signInReady":false}"""
        assertTrue("GOOGLE_CLIENT_ID" in assertIs<ApplicationError.InvalidInput>(refusal()).message)

        // Then: a server from before FIX-103, which sends its web page
        serverInfo = "<!doctype html>"
        serverInfoType = "text/html"
        assertTrue("needs updating" in assertIs<ApplicationError.InvalidInput>(refusal()).message)

        // Then: too many tries, and nothing there
        serverStatus = HttpStatusCode.TooManyRequests
        assertEquals(ApplicationError.RateLimited(null), refusal())
        isOnline = false
        assertEquals(ApplicationError.Offline, refusal())
    }
}
