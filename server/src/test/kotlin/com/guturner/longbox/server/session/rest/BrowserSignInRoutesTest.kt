package com.guturner.longbox.server.session.rest

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.common.ApplicationErrorDto
import com.guturner.longbox.contract.session.dtos.MeResponse
import com.guturner.longbox.contract.session.dtos.ServerInfoResponse
import com.guturner.longbox.contract.session.dtos.SignInCodeRequest
import com.guturner.longbox.contract.session.dtos.TokenResponse
import com.guturner.longbox.server.ServerUnderTest
import com.guturner.longbox.server.StandIns.Companion.OWNER_GOOGLE_TOKEN
import com.guturner.longbox.server.StandIns.Companion.STRANGER_GOOGLE_TOKEN
import com.guturner.longbox.server.apiJson
import com.guturner.longbox.server.backFromGoogle
import com.guturner.longbox.server.jsonBody
import com.guturner.longbox.server.longboxServer
import com.guturner.longbox.server.signInAt
import com.guturner.longbox.server.signInCookie
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.encodeURLParameter
import io.ktor.serialization.kotlinx.json.json
import java.security.MessageDigest
import java.time.Instant
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Signing in with a browser through the server's own Google client (FIX-103). The test is the app, the browser and Google. */
class BrowserSignInRoutesTest {
    private val verifier = "the-apps-own-secret-the-apps-own-secret-1234"
    private val appState = "app-state-0123456789"

    private fun challengeOf(verifier: String) =
        Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))

    private fun page(
        returnTo: String = SIGNED_IN,
        challenge: String = challengeOf(verifier),
        state: String = appState,
    ) = "$SIGN_IN?challenge=$challenge&state=$state&return_to=${returnTo.encodeURLParameter()}"

    private fun ServerUnderTest.browser(): HttpClient = createClient {
        followRedirects = false
        install(ContentNegotiation) { json(apiJson) }
    }

    private suspend fun HttpClient.trade(
        code: String,
        verifier: String = this@BrowserSignInRoutesTest.verifier,
        client: String = "native",
    ): HttpResponse = post(SIGN_IN) { jsonBody(SignInCodeRequest(code, verifier, client)) }

    /** The server's answer in the address it sent the browser to; the scheme is the app's own, which Url doesn't mind. */
    private fun String.answer(name: String): String? = Url(this).parameters[name]

    @Test
    fun testAPhoneSignsInKnowingOnlyTheServersAddress() = longboxServer {
        // Given
        val browser = browser()

        // When: the browser goes to Google and back
        val returnedTo = browser.signInAt(page(), OWNER_GOOGLE_TOKEN)

        // Then: it opens the app, with the state the app sent
        assertTrue(returnedTo.startsWith("$SIGNED_IN?"), returnedTo)
        assertEquals(appState, returnedTo.answer("state"))

        // When
        val tokens = browser.trade(assertNotNull(returnedTo.answer("code"))).body<TokenResponse>()

        // Then
        val me = browser.get("$API_V1/auth/me") { bearerAuth(tokens.accessToken) }
        assertEquals(MeResponse("guy@example.com", "Guy"), me.body<MeResponse>())
    }

    @Test
    fun testGoogleIsAskedWithTheServersOwnClientAndPkce() = longboxServer {
        // Given
        val browser = browser()
        val google = Url(assertNotNull(browser.get(page()).headers[HttpHeaders.Location]))

        // Then
        assertEquals("accounts.google.com", google.host)
        assertEquals("web-client", google.parameters["client_id"])
        assertEquals("S256", google.parameters["code_challenge_method"])
        assertEquals("http://localhost$CALLBACK", google.parameters["redirect_uri"])

        // When
        browser.signInAt(page(), OWNER_GOOGLE_TOKEN)

        // Then: traded with the secret, which the browser never saw
        val trade = outside.googleSignIn.trades.single()
        assertEquals("web-secret", trade["client_secret"])
        assertEquals("http://localhost$CALLBACK", trade["redirect_uri"])
        assertTrue("web-secret" !in google.toString())
    }

    @Test
    fun testTheWebAppGetsCookiesOnTheServersOwnPage() = longboxServer {
        // Given
        val browser = browser()

        // When
        val returnedTo = browser.signInAt(page(returnTo = "web"), OWNER_GOOGLE_TOKEN)
        val signedIn = browser.trade(assertNotNull(returnedTo.answer("code")), client = "web")

        // Then
        assertTrue(returnedTo.startsWith("http://localhost/?"), returnedTo)
        assertEquals(HttpStatusCode.NoContent, signedIn.status)
        assertTrue(signedIn.headers.getAll(HttpHeaders.SetCookie).orEmpty().any { it.startsWith("$ACCESS_COOKIE=") && "HttpOnly" in it })
    }

    @Test
    fun testTheDesktopAppIsReachedOnItsOwnMachine() = longboxServer {
        // When
        val returnedTo = browser().signInAt(page(returnTo = "http://127.0.0.1:51234/"), OWNER_GOOGLE_TOKEN)

        // Then
        assertTrue(returnedTo.startsWith("http://127.0.0.1:51234/?code="), returnedTo)
    }

    @Test
    fun testACodeWorksOnceAndOnlyForTheAppThatAsked() = longboxServer {
        // Given: two sign-ins, the first's code caught by another app on the phone
        val browser = browser()
        val caught = assertNotNull(browser.signInAt(page(), OWNER_GOOGLE_TOKEN).answer("code"))
        val used = assertNotNull(browser.signInAt(page(), OWNER_GOOGLE_TOKEN).answer("code"))

        // When
        val thief = browser.trade(caught, verifier = "not-the-secret-not-the-secret-not-the-secret")
        val first = browser.trade(used)
        val again = browser.trade(used)

        // Then: guessing also spends it
        assertEquals(HttpStatusCode.Unauthorized, thief.status)
        assertEquals("invalid_code", thief.body<ApplicationErrorDto>().code)
        assertEquals(HttpStatusCode.Unauthorized, browser.trade(caught).status)
        assertEquals(HttpStatusCode.OK, first.status)
        assertEquals(HttpStatusCode.Unauthorized, again.status)
    }

    @Test
    fun testACodeLeftLyingAroundExpires() = longboxServer {
        // Given
        outside.now = Instant.parse("2026-12-28T12:00:00Z")
        val browser = browser()
        val code = assertNotNull(browser.signInAt(page(), OWNER_GOOGLE_TOKEN).answer("code"))

        // When
        outside.now = Instant.parse("2026-12-28T12:02:01Z")

        // Then
        assertEquals(HttpStatusCode.Unauthorized, browser.trade(code).status)
    }

    @Test
    fun testTheAppIsToldWhyASignInDidNotWork() = longboxServer {
        // Given
        val browser = browser()

        // Then: an account off the allow-list, a user who backs out, an ID token that isn't Google's, and Google saying no
        assertEquals("not_allowed", browser.signInAt(page(), STRANGER_GOOGLE_TOKEN).answer("error"))
        assertEquals("cancelled", browser.signInAt(page(), googleCode = null).answer("error"))
        assertEquals("failed", browser.signInAt(page(), "forged").answer("error"))
        outside.googleSignIn.error = "invalid_grant"
        assertEquals("failed", browser.signInAt(page(), OWNER_GOOGLE_TOKEN).answer("error"))
        outside.googleSignIn.garbage = "<html>"
        assertEquals("failed", browser.signInAt(page(), OWNER_GOOGLE_TOKEN).answer("error"))

        // Then: none of which stops the next one
        outside.googleSignIn.error = null
        outside.googleSignIn.garbage = null
        assertNotNull(browser.signInAt(page(), OWNER_GOOGLE_TOKEN).answer("code"))
    }

    @Test
    fun testOnlyTheBrowserThatStartedCanFinish() = longboxServer {
        // Given: an attacker's own sign-in, which they'd like someone else's browser to finish
        val browser = browser()
        val opened = browser.get(page())
        val google = Url(assertNotNull(opened.headers[HttpHeaders.Location]))

        // Then
        for (cookie in listOf(null, "$SIGN_IN_COOKIE=another")) {
            val response = browser.backFromGoogle(google, OWNER_GOOGLE_TOKEN, cookie)
            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertNull(response.headers[HttpHeaders.Location])
        }
        assertEquals(HttpStatusCode.Found, browser.backFromGoogle(google, OWNER_GOOGLE_TOKEN, opened.signInCookie()).status)
        // …and it finishes once
        assertEquals(HttpStatusCode.BadRequest, browser.backFromGoogle(google, OWNER_GOOGLE_TOKEN, opened.signInCookie()).status)
    }

    @Test
    fun testTheBrowserIsNeverSentAnywhereButToTheApps() = longboxServer {
        // Given
        val browser = browser()
        val elsewhere = listOf(
            "https://evil.example",
            "http://127.0.0.1.evil.example:80/",
            "http://127.0.0.1:80/@evil.example/",
            "longbox://signed-in.evil",
            "",
        )

        // Then
        for (returnTo in elsewhere) assertEquals(HttpStatusCode.BadRequest, browser.get(page(returnTo = returnTo)).status, returnTo)
        assertEquals(HttpStatusCode.BadRequest, browser.get(page(challenge = "short")).status)
        assertEquals(HttpStatusCode.BadRequest, browser.get(page(state = "short")).status)
    }

    @Test
    fun testGoogleSendsTheBrowserToTheNameItCameBy() = longboxServer {
        // Given
        val browser = browser()
        suspend fun redirectUri(vararg headers: Pair<String, String>): String? {
            val opened = browser.get(page()) { headers.forEach { (name, value) -> header(name, value) } }
            val cookie = opened.headers.getAll(HttpHeaders.SetCookie).orEmpty().single { it.startsWith(SIGN_IN_COOKIE) }
            val redirect = Url(opened.headers[HttpHeaders.Location]!!).parameters["redirect_uri"]
            assertEquals(redirect!!.startsWith("https"), "Secure" in cookie, "a browser drops a Secure cookie sent over http")
            return redirect
        }

        // Then: https anywhere but on this machine, even when the proxy doesn't say so
        assertEquals("https://nas.example.ts.net$CALLBACK", redirectUri(HttpHeaders.XForwardedHost to "nas.example.ts.net"))
        assertEquals("https://longbox.example.com:8443$CALLBACK", redirectUri(HttpHeaders.XForwardedHost to "longbox.example.com:8443, inner"))
        assertEquals("http://localhost:8080$CALLBACK", redirectUri(HttpHeaders.XForwardedHost to "localhost:8080"))
    }

    @Test
    fun testAnAddressGivenInTheSettingsIsUsedInstead() = longboxServer({ it.copy(publicUrl = "https://comics.example.com") }) {
        // When
        val google = Url(assertNotNull(browser().get(page()).headers[HttpHeaders.Location]))

        // Then
        assertEquals("https://comics.example.com$CALLBACK", google.parameters["redirect_uri"])
    }

    @Test
    fun testAServerWithNoGoogleClientSaysSo() = longboxServer({ it.copy(auth = it.auth.copy(googleClient = null)) }) {
        // Given
        val browser = browser()

        // Then
        assertEquals(false, browser.get("$API_V1/server").body<ServerInfoResponse>().signInReady)
        val opened = browser.get(page())
        assertEquals(HttpStatusCode.ServiceUnavailable, opened.status)
        assertTrue("docs/SIGN-IN.md" in opened.bodyAsText())
    }

    @Test
    fun testOnceGoogleRefusesTheSecretItIsNotAskedAgain() = longboxServer {
        // Given: two people signing in at once with a wrong secret
        outside.googleSignIn.error = "invalid_client"
        val browser = browser()
        val other = browser.get(page())

        // When
        val refused = browser.signInAt(page(), OWNER_GOOGLE_TOKEN)
        browser.backFromGoogle(Url(other.headers[HttpHeaders.Location]!!), OWNER_GOOGLE_TOKEN, other.signInCookie())

        // Then
        assertEquals("failed", refused.answer("error"))
        assertEquals(1, outside.googleSignIn.trades.size)
        assertEquals(false, browser.get("$API_V1/server").body<ServerInfoResponse>().signInReady)
    }

    @Test
    fun testTheServerIsTheSameOneWhateverItsAddress() = longboxServer {
        // When
        val atHome = jsonClient().get("$API_V1/server").body<ServerInfoResponse>()
        val overTailscale = jsonClient().get("$API_V1/server") { header(HttpHeaders.XForwardedHost, "nas.example.ts.net") }.body<ServerInfoResponse>()

        // Then
        assertEquals(atHome, overTailscale)
        assertTrue(atHome.signInReady)
        assertNotEquals("", atHome.serverId)
    }

    private companion object {
        const val SIGN_IN = "$API_V1/auth/sign-in"
        const val CALLBACK = "$SIGN_IN/google"
        const val SIGNED_IN = "longbox://signed-in"
    }
}
