package com.guturner.longbox.server.common

import com.guturner.longbox.contract.common.ApplicationErrorDto
import com.guturner.longbox.contract.common.CSRF_HEADER
import com.guturner.longbox.server.TestSessions
import com.guturner.longbox.server.collecting.rest.userId
import com.guturner.longbox.server.jsonClient
import com.guturner.longbox.server.longboxApi
import com.guturner.longbox.server.session.rest.ACCESS_COOKIE
import com.guturner.longbox.server.session.rest.REFRESH_COOKIE
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.cookie
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SecurityTest {

    private val sessions = TestSessions()

    /** One protected endpoint, so these tests are about the security plugins and nothing else. */
    private fun ApplicationTestBuilder.api() = longboxApi(sessions.tokens) {
        authenticate(SESSION_AUTH) {
            get(WHOAMI) { call.respondText(call.userId().toString()) }
            post(WHOAMI) { call.respondText(call.userId().toString()) }
        }
    }

    // ── Authentication ───────────────────────────────────────────────────────

    @Test
    fun testRequestWithoutCredentialsIsUnauthorized() = testApplication {
        // Given
        api()

        // When
        val response = client.get(WHOAMI)

        // Then
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun testBearerTokenAuthenticatesNativeClients() = testApplication {
        // Given
        api()
        val session = sessions.signIn()

        // When
        val response = client.get(WHOAMI) { bearerAuth(session.tokens.accessToken) }

        // Then
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(session.user.id.toString(), response.bodyAsText())
    }

    @Test
    fun testAccessCookieAuthenticatesTheWebClient() = testApplication {
        // Given
        api()
        val session = sessions.signIn()

        // When
        val response = client.get(WHOAMI) { cookie(ACCESS_COOKIE, session.tokens.accessToken) }

        // Then
        assertEquals(session.user.id.toString(), response.bodyAsText())
    }

    @Test
    fun testUnknownTokenIsUnauthorized() = testApplication {
        // Given
        api()

        // When
        val response = client.get(WHOAMI) { bearerAuth("forged-token") }

        // Then
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun testRefreshTokenIsNotAnAccessToken() = testApplication {
        // Given
        api()
        val session = sessions.signIn()

        // When: the long-lived token only works at the refresh endpoint
        val response = client.get(WHOAMI) { bearerAuth(session.tokens.refreshToken) }

        // Then
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun testSignedOutTokenIsUnauthorized() = testApplication {
        // Given
        api()
        val session = sessions.signIn()
        sessions.tokens.signOut(session.tokens.accessToken)

        // When
        val response = client.get(WHOAMI) { bearerAuth(session.tokens.accessToken) }

        // Then
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    // ── CSRF ─────────────────────────────────────────────────────────────────

    @Test
    fun testCookieAuthenticatedPostWithoutCsrfHeaderIsForbidden() = testApplication {
        // Given: a cross-site form post rides along on the browser's cookie
        api()
        val session = sessions.signIn()

        // When
        val response = jsonClient().post(WHOAMI) { cookie(ACCESS_COOKIE, session.tokens.accessToken) }

        // Then: refused — a browser can't add the custom header cross-site without a CORS preflight
        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertEquals("csrf", response.body<ApplicationErrorDto>().code)
    }

    @Test
    fun testCookieAuthenticatedPostWithCsrfHeaderIsAllowed() = testApplication {
        // Given
        api()
        val session = sessions.signIn()

        // When
        val response = client.post(WHOAMI) {
            cookie(ACCESS_COOKIE, session.tokens.accessToken)
            header(CSRF_HEADER, "web")
        }

        // Then
        assertEquals(HttpStatusCode.OK, response.status)
    }

    @Test
    fun testRefreshCookieAloneAlsoRequiresCsrfHeader() = testApplication {
        // Given: only the refresh cookie, as on the web app's refresh call
        api()
        val session = sessions.signIn()

        // When
        val response = client.post(WHOAMI) { cookie(REFRESH_COOKIE, session.tokens.refreshToken) }

        // Then
        assertEquals(HttpStatusCode.Forbidden, response.status)
    }

    @Test
    fun testBearerPostNeedsNoCsrfHeader() = testApplication {
        // Given: native apps aren't browsers, so there is no ambient credential to abuse
        api()
        val session = sessions.signIn()

        // When
        val response = client.post(WHOAMI) { bearerAuth(session.tokens.accessToken) }

        // Then
        assertEquals(HttpStatusCode.OK, response.status)
    }

    @Test
    fun testCookieAuthenticatedGetNeedsNoCsrfHeader() = testApplication {
        // Given
        api()
        val session = sessions.signIn()

        // When: reads don't change state
        val response = client.get(WHOAMI) { cookie(ACCESS_COOKIE, session.tokens.accessToken) }

        // Then
        assertEquals(HttpStatusCode.OK, response.status)
    }

    // ── Response headers ─────────────────────────────────────────────────────

    @Test
    fun testSecurityHeadersAreSentOnEveryResponse() = testApplication {
        // Given
        api()

        // When: even on a rejected request
        val response = client.get(WHOAMI)

        // Then
        assertEquals("nosniff", response.headers["X-Content-Type-Options"])
        assertEquals("DENY", response.headers["X-Frame-Options"])
        assertEquals("no-referrer", response.headers["Referrer-Policy"])
        assertEquals("camera=(), microphone=(), geolocation=()", response.headers["Permissions-Policy"])
        val csp = response.headers["Content-Security-Policy"].orEmpty()
        assertTrue("default-src 'self'" in csp)
        assertTrue("frame-ancestors 'none'" in csp, "The app must not be framed (clickjacking)")
        assertTrue("object-src 'none'" in csp)
    }

    private companion object {
        const val WHOAMI = "/api/v1/whoami"
    }
}
