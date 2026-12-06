package com.guturner.longbox.server.session.rest

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.common.ApplicationErrorDto
import com.guturner.longbox.contract.common.CSRF_HEADER
import com.guturner.longbox.contract.session.dtos.GoogleSignInRequest
import com.guturner.longbox.contract.session.dtos.MeResponse
import com.guturner.longbox.contract.session.dtos.RefreshRequest
import com.guturner.longbox.contract.session.dtos.TokenResponse
import com.guturner.longbox.server.TestSessions
import com.guturner.longbox.server.TestSessions.Companion.OWNER_GOOGLE_TOKEN
import com.guturner.longbox.server.TestSessions.Companion.STRANGER_GOOGLE_TOKEN
import com.guturner.longbox.server.jsonClient
import com.guturner.longbox.server.longboxApi
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.cookie
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AuthRoutesTest {

    private val sessions = TestSessions()

    private fun ApplicationTestBuilder.api() = longboxApi(sessions.tokens) { authRoutes(sessions.tokens) }

    private suspend fun HttpClient.signIn(
        idToken: String = OWNER_GOOGLE_TOKEN,
        client: String = "native",
    ): HttpResponse = post("$API_V1/auth/google") {
        contentType(ContentType.Application.Json)
        setBody(GoogleSignInRequest(idToken, client))
    }

    /** The Set-Cookie header for [name], e.g. "lb_access=…; Max-Age=900; Path=/api; Secure; HttpOnly; SameSite=Strict". */
    private fun HttpResponse.setCookieHeader(name: String): String? = headers.getAll(HttpHeaders.SetCookie)?.firstOrNull { it.startsWith("$name=") }

    private fun String.cookieValue(): String = substringAfter('=').substringBefore(';')

    @Test
    fun testNativeSignInReturnsTokensInTheBody() = testApplication {
        // Given
        api()
        val client = jsonClient()

        // When
        val response = client.signIn(client = "native")

        // Then: usable straight away as a bearer token
        assertEquals(HttpStatusCode.OK, response.status)
        val tokens = response.body<TokenResponse>()
        assertEquals(15 * 60L, tokens.accessTokenExpiresInSeconds)
        assertNull(response.setCookieHeader(ACCESS_COOKIE), "Native clients get bearer tokens, not cookies")
        val me = client.get("$API_V1/auth/me") { bearerAuth(tokens.accessToken) }
        assertEquals(MeResponse("guy@example.com", "Guy"), me.body<MeResponse>())
    }

    @Test
    fun testWebSignInSetsHardenedCookiesInsteadOfReturningTokens() = testApplication {
        // Given
        api()

        // When
        val response = jsonClient().signIn(client = "web")

        // Then: nothing for page scripts to read
        assertEquals(HttpStatusCode.NoContent, response.status)
        val access = assertNotNull(response.setCookieHeader(ACCESS_COOKIE))
        val refresh = assertNotNull(response.setCookieHeader(REFRESH_COOKIE))
        for (cookie in listOf(access, refresh)) {
            assertTrue("Secure" in cookie, cookie)
            assertTrue("HttpOnly" in cookie, cookie)
            assertTrue("SameSite=Strict" in cookie, cookie)
        }
        // The refresh token is only ever sent to the auth endpoints
        assertTrue("Path=/api;" in access || access.endsWith("Path=/api"), access)
        assertTrue("Path=$API_V1/auth" in refresh, refresh)
    }

    @Test
    fun testUnverifiableGoogleTokenIsUnauthorized() = testApplication {
        // Given
        api()

        // When
        val response = jsonClient().signIn(idToken = "forged")

        // Then
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertEquals("invalid_token", response.body<ApplicationErrorDto>().code)
    }

    @Test
    fun testAccountNotOnAllowListIsForbidden() = testApplication {
        // Given
        api()

        // When
        val response = jsonClient().signIn(idToken = STRANGER_GOOGLE_TOKEN)

        // Then
        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertEquals("not_allowed", response.body<ApplicationErrorDto>().code)
    }

    @Test
    fun testOversizedIdTokenIsRejectedBeforeVerifying() = testApplication {
        // Given
        api()

        // When
        val response = jsonClient().signIn(idToken = "x".repeat(4_097))

        // Then: never handed to Google's verifier
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue(sessions.google.verified.isEmpty())
    }

    @Test
    fun testSignInIsRateLimited() = testApplication {
        // Given
        api()
        val client = jsonClient()

        // When: password-spraying pace
        val statuses = (1..11).map { client.signIn(idToken = "guess-$it").status }

        // Then: ten tries a minute, then throttled
        assertEquals(List(10) { HttpStatusCode.Unauthorized }, statuses.take(10))
        assertEquals(HttpStatusCode.TooManyRequests, statuses.last())
    }

    @Test
    fun testNativeRefreshReturnsNewTokens() = testApplication {
        // Given
        api()
        val client = jsonClient()
        val original = client.signIn().body<TokenResponse>()

        // When
        val response = client.post("$API_V1/auth/refresh") {
            contentType(ContentType.Application.Json)
            setBody(RefreshRequest(original.refreshToken))
        }

        // Then
        assertEquals(HttpStatusCode.OK, response.status)
        val refreshed = response.body<TokenResponse>()
        assertTrue(refreshed.refreshToken != original.refreshToken)
    }

    @Test
    fun testReusedRefreshTokenIsUnauthorized() = testApplication {
        // Given: the refresh token was already used once
        api()
        val client = jsonClient()
        val original = client.signIn().body<TokenResponse>()
        val refresh: suspend () -> HttpResponse = {
            client.post("$API_V1/auth/refresh") {
                contentType(ContentType.Application.Json)
                setBody(RefreshRequest(original.refreshToken))
            }
        }
        refresh()

        // When: it's presented again after the grace period
        sessions.now = sessions.now.plusSeconds(31)
        val replay = refresh()

        // Then
        assertEquals(HttpStatusCode.Unauthorized, replay.status)
        assertEquals("invalid_token", replay.body<ApplicationErrorDto>().code)
    }

    @Test
    fun testWebRefreshUsesAndRotatesCookies() = testApplication {
        // Given
        api()
        val client = jsonClient()
        val oldRefresh = assertNotNull(client.signIn(client = "web").setCookieHeader(REFRESH_COOKIE)).cookieValue()

        // When
        val response = client.post("$API_V1/auth/refresh") {
            cookie(REFRESH_COOKIE, oldRefresh)
            header(CSRF_HEADER, "web")
        }

        // Then: new cookies, still no tokens in the body
        assertEquals(HttpStatusCode.NoContent, response.status)
        val newRefresh = assertNotNull(response.setCookieHeader(REFRESH_COOKIE)).cookieValue()
        assertTrue(newRefresh != oldRefresh)
    }

    @Test
    fun testWebRequestsThatHitAnExpiredSessionTogetherAllRefresh() = testApplication {
        // Given: several requests got a 401 at once and each refreshes with the same cookie (FIX-66)
        api()
        val client = jsonClient()
        val refresh = assertNotNull(client.signIn(client = "web").setCookieHeader(REFRESH_COOKIE)).cookieValue()
        val refreshWithTheSameCookie: suspend () -> HttpResponse = {
            client.post("$API_V1/auth/refresh") {
                cookie(REFRESH_COOKIE, refresh)
                header(CSRF_HEADER, "web")
            }
        }

        // When
        val first = refreshWithTheSameCookie()
        val second = refreshWithTheSameCookie()

        // Then: the session survives, and both requests can carry on
        assertEquals(HttpStatusCode.NoContent, first.status)
        assertEquals(HttpStatusCode.NoContent, second.status)
        val latest = assertNotNull(second.setCookieHeader(ACCESS_COOKIE)).cookieValue()
        assertEquals(HttpStatusCode.OK, client.get("$API_V1/auth/me") { cookie(ACCESS_COOKIE, latest) }.status)
    }

    @Test
    fun testWebRefreshWithoutCsrfHeaderIsForbidden() = testApplication {
        // Given
        api()
        val client = jsonClient()
        val refresh = assertNotNull(client.signIn(client = "web").setCookieHeader(REFRESH_COOKIE)).cookieValue()

        // When
        val response = client.post("$API_V1/auth/refresh") { cookie(REFRESH_COOKIE, refresh) }

        // Then
        assertEquals(HttpStatusCode.Forbidden, response.status)
    }

    @Test
    fun testLogoutRevokesTokensAndClearsCookies() = testApplication {
        // Given
        api()
        val client = jsonClient()
        val tokens = client.signIn().body<TokenResponse>()

        // When
        val response = client.post("$API_V1/auth/logout") { bearerAuth(tokens.accessToken) }

        // Then
        assertEquals(HttpStatusCode.NoContent, response.status)
        assertTrue("Max-Age=0" in assertNotNull(response.setCookieHeader(ACCESS_COOKIE)))
        assertTrue("Max-Age=0" in assertNotNull(response.setCookieHeader(REFRESH_COOKIE)))
        assertEquals(HttpStatusCode.Unauthorized, client.get("$API_V1/auth/me") { bearerAuth(tokens.accessToken) }.status)
    }

    @Test
    fun testLogoutWithoutCredentialsStillSucceeds() = testApplication {
        // Given
        api()

        // When: e.g. a second tap on "Sign out"
        val response = jsonClient().post("$API_V1/auth/logout")

        // Then
        assertEquals(HttpStatusCode.NoContent, response.status)
    }

    @Test
    fun testMeRequiresSignIn() = testApplication {
        // Given
        api()

        // When
        val response = jsonClient().get("$API_V1/auth/me")

        // Then
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }
}
