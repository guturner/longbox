package com.guturner.longbox.desktop

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import io.ktor.http.parseUrlEncodedParameters
import kotlinx.coroutines.runBlocking
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.Base64
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The desktop app's Google sign-in (RFC 8252): the consent page opens in the system browser, Google sends the browser
 * back to a server on this machine with a code, and the code is traded for an ID token. Here the test is the browser
 * and stands in for Google; the loopback server is real.
 */
class GoogleLoopbackSignInTest {
    private val tokenRequests = mutableListOf<HttpRequestData>()
    private var tokenAnswer = HttpStatusCode.OK
    private var browserTab: Thread? = null
    private var shown: String? = null

    /** The page the browser was left on, once it has finished loading. */
    private val browserSaw: String? get() = browserTab?.join().let { shown }

    private fun google() = HttpClient(
        MockEngine { request ->
            tokenRequests += request
            respond("""{"id_token":"google-id-token","access_token":"unused"}""", tokenAnswer, headersOf(HttpHeaders.ContentType, "application/json"))
        },
    )

    /** A browser that follows the consent page straight back to the app, as Google does once the user picks an account. */
    private fun browser(redirect: (Url) -> String) = { consentPage: String ->
        val consent = Url(consentPage)
        browserTab = thread {
            val back = URI(redirect(consent)).toURL().openConnection() as HttpURLConnection
            shown = back.inputStream.bufferedReader().readText()
        }
        Unit
    }

    private fun signIn(openBrowser: (String) -> Unit) =
        GoogleLoopbackSignIn("desktop-client", "desktop-secret", openBrowser, http = ::google, timeoutMillis = 5_000)

    private val Url.redirectUri get() = parameters["redirect_uri"]!!
    private val Url.state get() = parameters["state"]!!

    @Test
    fun testTheCodeGoogleSendsBackIsTradedForAnIdToken() = runBlocking {
        // Given
        lateinit var consent: Url
        val signIn = signIn(
            browser {
                consent = it
                "${it.redirectUri}/?code=the-code&state=${it.state}"
            },
        )

        // When
        val token = signIn.requestIdToken()

        // Then: the ID token, and a page in the browser saying so
        assertEquals("google-id-token", token)
        assertTrue("Signed in" in browserSaw.orEmpty())

        // …asked for with PKCE (S256) and a loopback IP literal, as RFC 8252 requires
        assertEquals("https://accounts.google.com/o/oauth2/v2/auth", "${consent.protocol.name}://${consent.host}${consent.encodedPath}")
        assertEquals("desktop-client", consent.parameters["client_id"])
        assertEquals("code", consent.parameters["response_type"])
        assertEquals("S256", consent.parameters["code_challenge_method"])
        assertTrue(consent.redirectUri.startsWith("http://127.0.0.1:"))

        // …and a token request whose verifier hashes to that challenge
        val form = ((tokenRequests.single().body as OutgoingContent.ByteArrayContent).bytes().decodeToString()).parseUrlEncodedParameters()
        assertEquals("https://oauth2.googleapis.com/token", tokenRequests.single().url.toString())
        assertEquals("the-code", form["code"])
        assertEquals("authorization_code", form["grant_type"])
        assertEquals("desktop-secret", form["client_secret"])
        assertEquals(consent.redirectUri, form["redirect_uri"])
        val hashed = Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(form["code_verifier"]!!.toByteArray()))
        assertEquals(consent.parameters["code_challenge"], hashed)
    }

    @Test
    fun testAnAnswerForSomeoneElsesSignInIsRefused() = runBlocking {
        // Given: a redirect whose state doesn't match, as a forged one wouldn't (RFC 6749 §10.12)
        val signIn = signIn(browser { "${it.redirectUri}/?code=stolen-code&state=forged" })

        // When
        val token = signIn.requestIdToken()

        // Then: no code is traded
        assertNull(token)
        assertTrue("failed" in browserSaw.orEmpty())
        assertEquals(emptyList(), tokenRequests)
    }

    @Test
    fun testARefusedConsentIsNoSignIn() = runBlocking {
        // Given: the user cancels on Google's page, which sends back an error instead of a code
        val signIn = signIn(browser { "${it.redirectUri}/?error=access_denied&state=${it.state}" })

        // When
        val token = signIn.requestIdToken()

        // Then
        assertNull(token)
        assertEquals(emptyList(), tokenRequests)
    }

    @Test
    fun testGoogleRefusingTheCodeIsNoSignIn() = runBlocking {
        // Given
        tokenAnswer = HttpStatusCode.BadRequest
        val signIn = signIn(browser { "${it.redirectUri}/?code=expired-code&state=${it.state}" })

        // When
        val token = signIn.requestIdToken()

        // Then
        assertNull(token)
    }

    @Test
    fun testABrowserThatNeverComesBackGivesUp() = runBlocking {
        // Given: the browser tab is closed without signing in
        val signIn = GoogleLoopbackSignIn("desktop-client", "desktop-secret", openBrowser = {}, http = ::google, timeoutMillis = 200)

        // When
        val token = signIn.requestIdToken()

        // Then
        assertNull(token)
    }
}
