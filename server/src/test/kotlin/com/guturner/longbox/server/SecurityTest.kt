package com.guturner.longbox.server

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.common.ApplicationErrorDto
import com.guturner.longbox.contract.common.CSRF_HEADER
import com.guturner.longbox.contract.pulling.dtos.PullListChangesRequest
import com.guturner.longbox.contract.session.dtos.MeResponse
import com.guturner.longbox.server.jsonBody
import com.guturner.longbox.server.longboxServer
import com.guturner.longbox.server.session.rest.ACCESS_COOKIE
import com.guturner.longbox.server.session.rest.REFRESH_COOKIE
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.cookie
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.http.HttpStatusCode
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SecurityTest {

    @Test
    fun testRequestWithoutCredentialsIsUnauthorized() = longboxServer {
        // When
        val response = client.get(WHOAMI)

        // Then
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun testBearerTokenAuthenticatesNativeClients() = longboxServer {
        // Given
        val session = signIn()

        // When
        val response = jsonClient().get(WHOAMI) { bearerAuth(session.accessToken) }

        // Then
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("guy@example.com", response.body<MeResponse>().email)
    }

    @Test
    fun testAccessCookieAuthenticatesTheWebClient() = longboxServer {
        // Given
        val session = signIn()

        // When
        val response = jsonClient().get(WHOAMI) { cookie(ACCESS_COOKIE, session.accessToken) }

        // Then
        assertEquals("guy@example.com", response.body<MeResponse>().email)
    }

    @Test
    fun testUnknownTokenIsUnauthorized() = longboxServer {
        // When
        val response = client.get(WHOAMI) { bearerAuth("forged-token") }

        // Then
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun testRefreshTokenIsNotAnAccessToken() = longboxServer {
        // Given
        val session = signIn()

        // When: the long-lived token only works at the refresh endpoint
        val response = client.get(WHOAMI) { bearerAuth(session.refreshToken) }

        // Then
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun testSignedOutTokenIsUnauthorized() = longboxServer {
        // Given
        val session = signIn()
        client.post("$API_V1/auth/logout") { bearerAuth(session.accessToken) }

        // When
        val response = client.get(WHOAMI) { bearerAuth(session.accessToken) }

        // Then
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun testCookieAuthenticatedPostWithoutCsrfHeaderIsForbidden() = longboxServer {
        // Given: a cross-site form post rides along on the browser's cookie
        val session = signIn()

        // When
        val response = jsonClient().post(CHANGE) {
            cookie(ACCESS_COOKIE, session.accessToken)
            jsonBody(PullListChangesRequest(emptyList()))
        }

        // Then: refused — a browser can't add the custom header cross-site without a CORS preflight
        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertEquals("csrf", response.body<ApplicationErrorDto>().code)
    }

    @Test
    fun testCookieAuthenticatedPostWithCsrfHeaderIsAllowed() = longboxServer {
        // Given
        val session = signIn()

        // When
        val response = jsonClient().post(CHANGE) {
            cookie(ACCESS_COOKIE, session.accessToken)
            header(CSRF_HEADER, "web")
            jsonBody(PullListChangesRequest(emptyList()))
        }

        // Then
        assertEquals(HttpStatusCode.OK, response.status)
    }

    @Test
    fun testRefreshCookieAloneAlsoRequiresCsrfHeader() = longboxServer {
        // Given: only the refresh cookie, as on the web app's refresh call
        val session = signIn()

        // When
        val response = jsonClient().post(CHANGE) {
            cookie(REFRESH_COOKIE, session.refreshToken)
            jsonBody(PullListChangesRequest(emptyList()))
        }

        // Then
        assertEquals(HttpStatusCode.Forbidden, response.status)
    }

    @Test
    fun testBearerPostNeedsNoCsrfHeader() = longboxServer {
        // Given: native apps aren't browsers, so there is no ambient credential to abuse
        val session = signIn()

        // When
        val response = jsonClient().post(CHANGE) {
            bearerAuth(session.accessToken)
            jsonBody(PullListChangesRequest(emptyList()))
        }

        // Then
        assertEquals(HttpStatusCode.OK, response.status)
    }

    @Test
    fun testCookieAuthenticatedGetNeedsNoCsrfHeader() = longboxServer {
        // Given
        val session = signIn()

        // When: reads don't change state
        val response = client.get(WHOAMI) { cookie(ACCESS_COOKIE, session.accessToken) }

        // Then
        assertEquals(HttpStatusCode.OK, response.status)
    }

    @Test
    fun testSecurityHeadersAreSentOnEveryResponse() = longboxServer {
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
        const val WHOAMI = "$API_V1/auth/me"

        /** A change that needs a session, and changes nothing. */
        const val CHANGE = "$API_V1/pull-list/changes"
    }
}
