package com.guturner.longbox.server

import com.guturner.longbox.contract.collecting.dtos.ComicBookCollectionEntryDto
import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.common.ApplicationErrorDto
import com.guturner.longbox.contract.common.CSRF_HEADER
import com.guturner.longbox.contract.common.REQUEST_ID_HEADER
import com.guturner.longbox.contract.scanning.dtos.ScanRequest
import com.guturner.longbox.contract.session.dtos.GoogleSignInRequest
import com.guturner.longbox.server.common.IntegrationsConfig
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.options
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import java.util.Base64
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * The server as a whole (see [ServerUnderTest]), for what belongs to no one feature's routes: the wiring, the
 * background jobs, the plugins every request goes through, starting, stopping, and losing the database.
 */
class ServerEndToEndTest {

    /** With its published pace for Metron, and the web app served from [WEB_ORIGIN]. */
    private fun longbox(test: suspend ServerUnderTest.() -> Unit) = longboxServer({
        it.copy(integrations = IntegrationsConfig(), allowedWebOrigins = listOf(WEB_ORIGIN))
    }) {
        metron.issues += FakeMetron.Issue(id = 140_000, upc = ABSOLUTE_BATMAN_1, series = "Absolute Batman", number = "1")
        test()
    }

    @Test
    fun testDiagnosticsTellHowTheServerIsAndNothingSecret() = longbox {
        // Given
        val app = signedIn()

        // When
        val answer = app.get("$API_V1/diagnostics").bodyAsText()

        // Then: a real pool and schema, and none of what the server was configured with
        assertTrue("\"reachable\":true" in answer, answer)
        assertTrue(Regex("\"schemaVersion\":\"\\d+\"").containsMatchIn(answer), answer)
        assertTrue("\"provider\":\"ebay\",\"status\":\"NO_KEYS\"" in answer, answer)
        // The database's user and password can be a word as plain as "test" or "longbox"; as a value, it would be quoted.
        val secrets = with(config) { listOf(database.jdbcUrl, database.password, metron.password, metron.username) + auth.allowedEmails + auth.googleClientIds }
        assertEquals(emptyList(), secrets.filter { "\"$it\"" in answer }, answer)
    }

    @Test
    fun testARequestKeepsTheIdItsAppGaveItUnlessItCouldForgeALogLine() = longbox {
        // When
        val kept = client.get("/healthz") { header(REQUEST_ID_HEADER, "abc-123") }
        val replaced = client.get("/healthz") { header(REQUEST_ID_HEADER, "abc] INFO forged") }

        // Then
        assertEquals("abc-123", kept.headers[REQUEST_ID_HEADER])
        assertEquals(36, replaced.headers[REQUEST_ID_HEADER]?.length)
    }

    @Test
    fun testHealthCheckReachesTheDatabase() = longbox {
        // When
        val response = client.get("/healthz")

        // Then
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("""{"status":"ok"}""", response.bodyAsText())
    }

    @Test
    fun testAScanIsLookedUpInMetronAndLandsInTheLibrary() = longbox {
        // Given: Metron answers only once the scan has been
        val lookup = CompletableDeferred<Unit>()
        metron.hold = lookup
        val app = signedIn()

        // When: a scan is sent, as the apps send one
        val queued = app.scan()

        // Then: accepted at once, and looked up in the background through the real Metron client and cache
        assertEquals(HttpStatusCode.Accepted, queued.status)
        assertEquals("PENDING", queued.body<ComicBookCollectionEntryDto>().state)
        lookup.complete(Unit)
        val entry = app.libraryOnceLookedUp().single()
        assertEquals("IN_STACK", entry.state)
        assertEquals(140_000L, entry.comicBook?.id)
        assertEquals("Absolute Batman", entry.comicBook?.series?.name)

        // …with Metron asked by barcode, the credentials in the header and never in the URL
        val byUpc = metron.requests.first { it.url.parameters["upc"] != null }
        assertEquals(ABSOLUTE_BATMAN_1, byUpc.url.parameters["upc"])
        assertEquals("Basic " + Base64.getEncoder().encodeToString("guy:s3cret".toByteArray()), byUpc.headers[HttpHeaders.Authorization])
        assertTrue(metron.requests.none { "s3cret" in it.url.toString() })
    }

    @Test
    fun testStoppingTheServerSavesTheLastApiUsageAndGivesBackItsConnections() {
        val database = TestDatabase.cleanConfig()

        // Given: the connections open before the server starts (the test database's own)
        fun <T> query(
            sql: String,
            read: (java.sql.ResultSet) -> T,
        ): T = java.sql.DriverManager.getConnection(database.jdbcUrl, database.username, database.password).use { connection ->
            connection.createStatement().executeQuery(sql).use {
                it.next()
                read(it)
            }
        }
        val openConnections = "select count(*) from pg_stat_activity where datname = current_database() and application_name = 'PostgreSQL JDBC Driver'"
        val before = query(openConnections) { it.getInt(1) }

        // When: a scan is looked up in Metron, counted for the API monitor, and the server is stopped
        longbox {
            val app = signedIn()
            app.scan()
            app.libraryOnceLookedUp()
        }

        // Then: the count was written on the way out, and the server's pool closed
        assertTrue(query("select coalesce(sum(requests), 0) from api_usage where provider = 'metron'") { it.getInt(1) } > 0, "no Metron requests were saved")
        assertEquals(before, query(openConnections) { it.getInt(1) }, "connections left open")
    }

    @Test
    fun testTheSecondCopyComesFromTheCacheWithoutAskingMetron() = longbox {
        // Given: one copy already looked up
        val app = signedIn()
        app.scan()
        app.libraryOnceLookedUp()
        val asked = metron.requests.size

        // When: a second copy of the same comic is scanned
        app.scan()
        val entries = app.libraryOnceLookedUp()

        // Then: both are in the library, and Metron wasn't asked again
        assertEquals(2, entries.sumOf { it.copyCount })
        assertEquals(asked, metron.requests.size)
    }

    @Test
    fun testAScanReplayedAfterADroppedConnectionIsAddedOnce() = longbox {
        // Given: the app's outbox sends the same scan twice
        val app = signedIn()
        val mutation = UUID.randomUUID().toString()

        // When
        app.scan(clientMutationId = mutation)
        app.scan(clientMutationId = mutation)

        // Then
        assertEquals(1, app.libraryOnceLookedUp().sumOf { it.copyCount })
    }

    @Test
    fun testAScanMetronDoesNotKnowIsMarkedLookupFailed() = longbox {
        // Given
        val app = signedIn()

        // When
        app.scan("07148602498900111")

        // Then
        assertEquals("LOOKUP_FAILED", app.libraryOnceLookedUp().single().state)
    }

    @Test
    fun testOnceMetronRejectsTheCredentialsNoMoreRequestsAreSent() = longbox {
        // Given: Metron refuses our credentials
        metron.failWith = HttpStatusCode.Unauthorized
        val app = signedIn()

        // When: three different comics are scanned
        listOf(ABSOLUTE_BATMAN_1, "07148602498900111", "76194137306500111").forEach { app.scan(it) }
        val started = TimeSource.Monotonic.markNow()
        while (started.elapsedNow() < 5.seconds && metron.requests.isEmpty()) delay(50)
        delay(1_000) // long enough for the worker to have tried the other two

        // Then: one request with the bad credentials, never another
        assertEquals(1, metron.requests.size)
        assertTrue(app.library().all { it.state == "PENDING" })
    }

    @Test
    fun testTheWebAppSignsInWithCookiesAndMustSendTheCsrfHeader() = longbox {
        // Given: the web app's browser, which keeps cookies
        val browser = createClient {
            install(ContentNegotiation) { json(apiJson) }
            install(HttpCookies)
            // The cookies are Secure, so the browser only sends them over HTTPS.
            install(io.ktor.client.plugins.DefaultRequest) { url("https://localhost") }
        }
        val signIn = browser.post("$API_V1/auth/google") { jsonBody(GoogleSignInRequest(StandIns.OWNER_GOOGLE_TOKEN, client = "web")) }

        // When: a change is sent with and without the CSRF header
        val forged = browser.post("$API_V1/collection/scans") { jsonBody(ScanRequest(ABSOLUTE_BATMAN_1.take(12), ABSOLUTE_BATMAN_1.drop(12))) }
        val genuine = browser.post("$API_V1/collection/scans") {
            header(CSRF_HEADER, "1")
            jsonBody(ScanRequest(ABSOLUTE_BATMAN_1.take(12), ABSOLUTE_BATMAN_1.drop(12)))
        }

        // Then: the tokens came as cookies, and only the request with the header got through
        assertTrue(signIn.status.isSuccess())
        assertTrue(signIn.headers.getAll(HttpHeaders.SetCookie).orEmpty().any { it.startsWith("lb_access=") && "HttpOnly" in it })
        assertEquals(HttpStatusCode.Forbidden, forged.status)
        assertEquals("csrf", forged.body<ApplicationErrorDto>().code)
        assertEquals(HttpStatusCode.Accepted, genuine.status)
    }

    @Test
    fun testCorsLetsOnlyTheConfiguredWebOriginIn() = longbox {
        // When: browsers ask before a cross-origin change
        fun preflight(origin: String) = suspend {
            client.options("$API_V1/collection/scans") {
                header(HttpHeaders.Origin, origin)
                header(HttpHeaders.AccessControlRequestMethod, "POST")
                header(HttpHeaders.AccessControlRequestHeaders, "content-type,$CSRF_HEADER")
            }
        }
        val allowed = preflight(WEB_ORIGIN)()
        val other = preflight("https://evil.example")()

        // Then
        assertEquals(WEB_ORIGIN, allowed.headers[HttpHeaders.AccessControlAllowOrigin])
        assertEquals("true", allowed.headers[HttpHeaders.AccessControlAllowCredentials])
        assertNull(other.headers[HttpHeaders.AccessControlAllowOrigin])
    }

    @Test
    fun testWithTheDatabaseGoneTheServerSaysItsDownAndGivesNothingAway() {
        // Given: a database of its own, so taking it away breaks no other test
        val (database, drop) = TestDatabase.disposable()
        longboxServer({ it.copy(database = database) }) {
            val app = signedIn()
            assertEquals(HttpStatusCode.OK, client.get("/healthz").status)

            // When
            drop()
            val health = client.get("/healthz")
            val library = app.get("$API_V1/collection")

            // Then: the apps go offline on the first, and the second says nothing about why
            assertEquals(HttpStatusCode.ServiceUnavailable, health.status)
            assertEquals(HttpStatusCode.InternalServerError, library.status)
            assertEquals(ApplicationErrorDto("internal", "Something went wrong"), library.body<ApplicationErrorDto>())
        }
    }

    private companion object {
        const val WEB_ORIGIN = "http://localhost:8081"
    }
}
