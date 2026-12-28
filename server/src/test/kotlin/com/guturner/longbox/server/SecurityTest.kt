package com.guturner.longbox.server

import com.guturner.longbox.contract.collecting.dtos.CatalogLookupRequest
import com.guturner.longbox.contract.collecting.dtos.ComicBookCollectionEntryDto
import com.guturner.longbox.contract.collecting.dtos.LinkEntryRequest
import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.common.ApplicationErrorDto
import com.guturner.longbox.contract.common.CSRF_HEADER
import com.guturner.longbox.contract.pulling.dtos.PullListChangesRequest
import com.guturner.longbox.contract.scanning.dtos.ScanRequest
import com.guturner.longbox.contract.session.dtos.MeResponse
import com.guturner.longbox.contract.sorting.dtos.ContainerDto
import com.guturner.longbox.contract.sorting.dtos.CreateContainerRequest
import com.guturner.longbox.contract.sorting.dtos.EntrySortLevelDto
import com.guturner.longbox.contract.sorting.dtos.MoveComicBookCollectionEntryToContainerRequest
import com.guturner.longbox.contract.sorting.dtos.MoveComicBookDividerRequest
import com.guturner.longbox.contract.sorting.dtos.RenameContainerRequest
import com.guturner.longbox.contract.sorting.dtos.SaveComicBookDividerRequest
import com.guturner.longbox.contract.sorting.dtos.UpdateContainerEntrySortRequest
import com.guturner.longbox.contract.sorting.dtos.UpdateContainerLabelRequest
import com.guturner.longbox.contract.tagging.dtos.AttachUserStoryArcRequest
import com.guturner.longbox.contract.tagging.dtos.SaveUserStoryArcRequest
import com.guturner.longbox.contract.tagging.dtos.UserStoryArcDto
import com.guturner.longbox.server.StandIns.Companion.FRIEND_GOOGLE_TOKEN
import com.guturner.longbox.server.jsonBody
import com.guturner.longbox.server.longboxServer
import com.guturner.longbox.server.session.rest.ACCESS_COOKIE
import com.guturner.longbox.server.session.rest.REFRESH_COOKIE
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.cookie
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import java.time.Duration
import java.time.Instant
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

    @Test
    fun testNothingOfAnotherAccountsCanBeReachedByItsId() = longboxServer {
        // Given: a box with a divider and a comic in it, an arc on that comic, and a scan still to be looked up (it's the past)
        outside.now = Instant.now().minus(Duration.ofHours(1))
        metron.issues += FakeMetron.Issue(1, "75960609558200911", "Absolute Batman", "9")
        val alice = signedIn()
        val bob = signedIn(FRIEND_GOOGLE_TOKEN)
        suspend fun HttpClient.boxNamed(name: String): ContainerDto = post("$API_V1/containers") { jsonBody(CreateContainerRequest(name, "SHORT_BOX")) }.body()
        suspend fun HttpClient.scanned(code: String): String =
            post("$API_V1/collection/scans") { jsonBody(ScanRequest(code.take(12), code.drop(12))) }.body<ComicBookCollectionEntryDto>().id
        val box = alice.boxNamed("Alice's")
        val divider = alice.post("$API_V1/containers/${box.id}/dividers") { jsonBody(SaveComicBookDividerRequest("Owls", "PINK", 0)) }
            .body<ContainerDto>().dividers.single().id
        val comic = givenComic(box)
        val scan = alice.scanned("75960609558200111")
        val arc = alice.post("$API_V1/story-arcs") { jsonBody(SaveUserStoryArcRequest("Knightfall")) }.body<UserStoryArcDto>().id
        val attach = AttachUserStoryArcRequest(listOf(comic))
        alice.post("$API_V1/story-arcs/$arc/entries") { jsonBody(attach) }
        val bobsBox = bob.boxNamed("Bob's")
        val bobsComic = bob.scanned("75960609558200211")

        // Every request that names something of Alice's by its id, those that take things away last
        val containers = "$API_V1/containers"
        val collection = "$API_V1/collection"
        val arcs = "$API_V1/story-arcs"
        val move = MoveComicBookCollectionEntryToContainerRequest(comic)
        val requests: Map<String, suspend HttpClient.() -> HttpResponse> = linkedMapOf(
            "rename a box" to { patch("$containers/${box.id}") { jsonBody(RenameContainerRequest("Bob's now")) } },
            "label a box" to { patch("$containers/${box.id}/label") { jsonBody(UpdateContainerLabelRequest("DC")) } },
            "sort a box" to { put("$containers/${box.id}/entry-sort") { jsonBody(UpdateContainerEntrySortRequest(listOf(EntrySortLevelDto("TITLE")))) } },
            "move a comic" to { post("$containers/${box.id}/entries") { jsonBody(move) } },
            "add a divider" to { post("$containers/${box.id}/dividers") { jsonBody(SaveComicBookDividerRequest("Bob", "BLACK", 0)) } },
            "change a divider" to { put("$containers/${box.id}/dividers/$divider") { jsonBody(SaveComicBookDividerRequest("Bob", "BLACK", 0)) } },
            "move a divider" to { put("$containers/${box.id}/dividers/$divider/position") { jsonBody(MoveComicBookDividerRequest(1)) } },
            "pause a lookup" to { put("$collection/$scan/lookup") { jsonBody(CatalogLookupRequest("PAUSE")) } },
            "link a scan" to { put("$collection/$scan/link") { jsonBody(LinkEntryRequest(1)) } },
            "unlink a scan" to { delete("$collection/$scan/link") },
            "change an arc" to { put("$arcs/$arc") { jsonBody(SaveUserStoryArcRequest("Bob's now")) } },
            "attach an arc" to { post("$arcs/$arc/entries") { jsonBody(attach) } },
            "detach an arc" to { delete("$arcs/$arc/entries/$comic") },
            "remove a divider" to { delete("$containers/${box.id}/dividers/$divider") },
            "take a comic out" to { delete("$containers/${box.id}/entries/$comic") },
            "delete an arc" to { delete("$arcs/$arc") },
            "remove a comic" to { delete("$collection/$comic") },
            "delete a box" to { delete("$containers/${box.id}") },
        )
        suspend fun everythingOf(account: HttpClient) = listOf(containers, collection, arcs).map { account.get(it).bodyAsText() }
        val before = everythingOf(alice)

        // When: Bob sends each, and tries mixing Alice's things with his own
        val answers = requests.mapValues { (_, send) -> bob.send().status } + mapOf(
            "take her comic" to bob.post("$containers/${bobsBox.id}/entries") { jsonBody(move) }.status,
            "file in her box" to bob.post("$containers/${box.id}/entries") { jsonBody(MoveComicBookCollectionEntryToContainerRequest(bobsComic)) }.status,
        )

        // Then: to Bob none of it exists, and Alice's is as it was
        assertEquals(answers.mapValues { HttpStatusCode.NotFound }, answers)
        assertEquals(before, everythingOf(alice))

        // Then: the same requests are Alice's to send, so it was Bob being refused and not the requests
        assertEquals(emptyMap(), requests.mapValues { (_, send) -> alice.send().status }.filterValues { !it.isSuccess() })
    }

    private companion object {
        const val WHOAMI = "$API_V1/auth/me"

        /** A change that needs a session, and changes nothing. */
        const val CHANGE = "$API_V1/pull-list/changes"
    }
}
