package com.guturner.longbox.server

import com.guturner.longbox.contract.collecting.dtos.CollectionResponse
import com.guturner.longbox.contract.collecting.dtos.ComicBookCollectionEntryDto
import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.common.ApplicationErrorDto
import com.guturner.longbox.contract.common.CSRF_HEADER
import com.guturner.longbox.contract.common.REQUEST_ID_HEADER
import com.guturner.longbox.contract.scanning.dtos.ScanRequest
import com.guturner.longbox.contract.session.dtos.GoogleSignInRequest
import com.guturner.longbox.contract.session.dtos.MeResponse
import com.guturner.longbox.contract.session.dtos.TokenResponse
import com.guturner.longbox.server.common.AppConfig
import com.guturner.longbox.server.common.AuthConfig
import com.guturner.longbox.server.common.IntegrationsConfig
import com.guturner.longbox.server.common.MetronConfig
import com.guturner.longbox.server.session.entities.VerifiedGoogleUser
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.options
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.delay
import java.util.Base64
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * The whole server, as `main` builds it: [module] wires every route, service, store and background job against a
 * real, Flyway-migrated Postgres. Only what lies outside the server is stood in for: Google sign-in, Metron (behind
 * the real Metron client, cache and scan worker) and cover image hosts. Route tests elsewhere build their own small
 * HTTP stack; these catch what those can't, like a store left out of the wiring or a plugin installed in the wrong
 * order.
 */
class ServerEndToEndTest {
    private val metron = FakeMetron()
    private val google = FakeGoogleIdentityVerifier().apply {
        identities[OWNER_TOKEN] = VerifiedGoogleUser("google-sub-owner", "guy@example.com", "Guy")
        identities[FRIEND_TOKEN] = VerifiedGoogleUser("google-sub-friend", "friend@example.com", "Friend")
        identities[STRANGER_TOKEN] = VerifiedGoogleUser("google-sub-stranger", "stranger@example.com", null)
    }
    private val imageRequests = mutableListOf<String>()

    private lateinit var config: AppConfig

    @BeforeTest
    fun setUp() {
        config = AppConfig(
            port = 0,
            database = TestDatabase.cleanConfig(),
            metron = MetronConfig("guy", "s3cret", "Longbox/test", requestsPerMinute = 18, requestsPerDay = 4_500),
            ebay = null,
            comicVine = null,
            integrations = IntegrationsConfig(),
            auth = AuthConfig(googleClientIds = listOf("android-client"), allowedEmails = listOf("guy@example.com", "friend@example.com")),
            allowedWebOrigins = listOf(WEB_ORIGIN),
            behindProxy = true,
        )
        metron.issues += FakeMetron.Issue(id = 140_000, upc = ABSOLUTE_BATMAN_1, series = "Absolute Batman", number = "1")
    }

    private fun longbox(test: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application {
            module(
                config,
                OutsideServices(
                    googleIdentity = { google },
                    metronHttp = metron::httpClient,
                    imageHttp = {
                        HttpClient(
                            MockEngine { request ->
                                imageRequests += request.url.toString()
                                respond(byteArrayOf(1, 2, 3), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "image/jpeg"))
                            },
                        )
                    },
                ),
            )
        }
        test()
    }

    private fun ApplicationTestBuilder.api(accessToken: String? = null) = createClient {
        install(ContentNegotiation) { json(apiJson) }
        if (accessToken != null) {
            install(io.ktor.client.plugins.DefaultRequest) { headers.append(HttpHeaders.Authorization, "Bearer $accessToken") }
        }
    }

    private suspend fun ApplicationTestBuilder.signIn(googleToken: String = OWNER_TOKEN): String = api()
        .post("$API_V1/auth/google") { json(GoogleSignInRequest(googleToken, client = "android")) }
        .body<TokenResponse>().accessToken

    private suspend fun ApplicationTestBuilder.scan(
        accessToken: String,
        code: String = ABSOLUTE_BATMAN_1,
        clientMutationId: String = UUID.randomUUID().toString(),
    ) = api(accessToken).post("$API_V1/collection/scans") { json(ScanRequest(code.take(12), code.drop(12), clientMutationId)) }

    private suspend fun ApplicationTestBuilder.library(accessToken: String): List<ComicBookCollectionEntryDto> =
        api(accessToken).get("$API_V1/collection").body<CollectionResponse>().entries

    /** Waits for the background scan worker, which runs on its own as it does in production. */
    private suspend fun ApplicationTestBuilder.libraryOnceLookedUp(accessToken: String): List<ComicBookCollectionEntryDto> {
        val started = TimeSource.Monotonic.markNow()
        while (started.elapsedNow() < 20.seconds) {
            val entries = library(accessToken)
            if (entries.isNotEmpty() && entries.none { it.state == "PENDING" }) return entries
            delay(100)
        }
        error("The scan worker never looked the scans up")
    }

    @Test
    fun testDiagnosticsTellHowTheServerIsAndNothingSecret() = longbox {
        // Given
        val token = signIn()

        // When
        val answer = api(token).get("$API_V1/diagnostics").bodyAsText()

        // Then: a real pool and schema, and none of what the server was configured with
        assertTrue("\"reachable\":true" in answer, answer)
        assertTrue(Regex("\"schemaVersion\":\"\\d+\"").containsMatchIn(answer), answer)
        assertTrue("\"provider\":\"ebay\",\"status\":\"NO_KEYS\"" in answer, answer)
        val secrets = with(config) { listOf(database.jdbcUrl, database.password, metron.password, metron.username) + auth.allowedEmails + auth.googleClientIds }
        // The test database's user and password can be a word as plain as "test" or "longbox"; as a value, it would be quoted.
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
        // Given
        val token = signIn()

        // When: a scan is sent, as the apps send one
        val queued = scan(token)

        // Then: accepted at once, and looked up in the background through the real Metron client and cache
        assertEquals(HttpStatusCode.Accepted, queued.status)
        assertEquals("PENDING", queued.body<ComicBookCollectionEntryDto>().state)
        val entry = libraryOnceLookedUp(token).single()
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
        // Given: the connections open before the server starts (the test database's own)
        fun <T> query(
            sql: String,
            read: (java.sql.ResultSet) -> T,
        ): T = java.sql.DriverManager.getConnection(config.database.jdbcUrl, config.database.username, config.database.password).use { connection ->
            connection.createStatement().executeQuery(sql).use {
                it.next()
                read(it)
            }
        }
        val openConnections = "select count(*) from pg_stat_activity where datname = current_database() and application_name = 'PostgreSQL JDBC Driver'"
        val before = query(openConnections) { it.getInt(1) }

        // When: a scan is looked up in Metron, counted for the API monitor, and the server is stopped
        longbox {
            val token = signIn()
            scan(token)
            libraryOnceLookedUp(token)
        }

        // Then: the count was written on the way out, and the server's pool closed
        assertTrue(query("select coalesce(sum(requests), 0) from api_usage where provider = 'metron'") { it.getInt(1) } > 0, "no Metron requests were saved")
        assertEquals(before, query(openConnections) { it.getInt(1) }, "connections left open")
    }

    @Test
    fun testTheSecondCopyComesFromTheCacheWithoutAskingMetron() = longbox {
        // Given: one copy already looked up
        val token = signIn()
        scan(token)
        libraryOnceLookedUp(token)
        val asked = metron.requests.size

        // When: a second copy of the same comic is scanned
        scan(token)
        val entries = libraryOnceLookedUp(token)

        // Then: both are in the library, and Metron wasn't asked again
        assertEquals(2, entries.sumOf { it.copyCount })
        assertEquals(asked, metron.requests.size)
    }

    @Test
    fun testAScanReplayedAfterADroppedConnectionIsAddedOnce() = longbox {
        // Given: the app's outbox sends the same scan twice
        val token = signIn()
        val mutation = UUID.randomUUID().toString()

        // When
        scan(token, clientMutationId = mutation)
        scan(token, clientMutationId = mutation)

        // Then
        assertEquals(1, libraryOnceLookedUp(token).sumOf { it.copyCount })
    }

    @Test
    fun testAScanMetronDoesNotKnowIsMarkedLookupFailed() = longbox {
        // Given
        val token = signIn()

        // When
        scan(token, code = "07148602498900111")

        // Then
        assertEquals("LOOKUP_FAILED", libraryOnceLookedUp(token).single().state)
    }

    @Test
    fun testOnceMetronRejectsTheCredentialsNoMoreRequestsAreSent() = longbox {
        // Given: Metron refuses our credentials
        metron.failWith = HttpStatusCode.Unauthorized
        val token = signIn()

        // When: three different comics are scanned
        listOf(ABSOLUTE_BATMAN_1, "07148602498900111", "76194137306500111").forEach { scan(token, code = it) }
        val started = TimeSource.Monotonic.markNow()
        while (started.elapsedNow() < 5.seconds && metron.requests.isEmpty()) delay(50)
        delay(1_000) // long enough for the worker to have tried the other two

        // Then: one request with the bad credentials, never another
        assertEquals(1, metron.requests.size)
        assertTrue(library(token).all { it.state == "PENDING" })
    }

    @Test
    fun testEachAccountSeesOnlyItsOwnLibrary() = longbox {
        // Given: the owner has a comic
        val owner = signIn()
        scan(owner)
        libraryOnceLookedUp(owner)

        // When
        val friendsLibrary = library(signIn(FRIEND_TOKEN))

        // Then
        assertEquals(emptyList(), friendsLibrary)
    }

    @Test
    fun testMeNamesTheSignedInAccount() = longbox {
        // When
        val me = api(signIn()).get("$API_V1/auth/me").body<MeResponse>()

        // Then
        assertEquals(MeResponse("guy@example.com", "Guy"), me)
    }

    @Test
    fun testAnAccountOffTheAllowListCannotSignIn() = longbox {
        // When
        val response = api().post("$API_V1/auth/google") { json(GoogleSignInRequest(STRANGER_TOKEN, client = "android")) }

        // Then
        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertEquals("not_allowed", response.body<ApplicationErrorDto>().code)
    }

    @Test
    fun testTheApiNeedsASession() = longbox {
        // When
        val response = client.get("$API_V1/collection")

        // Then
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun testAMalformedBodyIsABadRequestNotAnError() = longbox {
        // When
        val response = api(signIn()).post("$API_V1/collection/scans") {
            contentType(ContentType.Application.Json)
            setBody("""{"code": """)
        }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals(ApplicationErrorDto("bad_request", "Malformed request"), response.body<ApplicationErrorDto>())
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
        val signIn = browser.post("$API_V1/auth/google") { json(GoogleSignInRequest(OWNER_TOKEN, client = "web")) }

        // When: a change is sent with and without the CSRF header
        val forged = browser.post("$API_V1/collection/scans") { json(ScanRequest(ABSOLUTE_BATMAN_1.take(12), ABSOLUTE_BATMAN_1.drop(12))) }
        val genuine = browser.post("$API_V1/collection/scans") {
            header(CSRF_HEADER, "1")
            json(ScanRequest(ABSOLUTE_BATMAN_1.take(12), ABSOLUTE_BATMAN_1.drop(12)))
        }

        // Then: the tokens came as cookies, and only the request with the header got through
        assertTrue(signIn.status.isSuccessStatus())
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
    fun testEveryResponseCarriesTheSecurityHeaders() = longbox {
        // When
        val response = client.get("/healthz")

        // Then
        assertEquals("nosniff", response.headers["X-Content-Type-Options"])
        assertEquals("DENY", response.headers["X-Frame-Options"])
        assertEquals("no-referrer", response.headers["Referrer-Policy"])
        assertNotNull(response.headers["Content-Security-Policy"])
    }

    @Test
    fun testTheImageProxyFetchesOnlyFromCoverHosts() = longbox {
        // Given
        val api = api(signIn())

        // When
        val cover = api.get("$API_V1/image?src=https://static.metron.cloud/media/issue/absolute-batman-1.jpg")
        val internal = api.get("$API_V1/image?src=https://169.254.169.254/latest/meta-data/")

        // Then: the cover is proxied, and the internal address is never fetched
        assertEquals(HttpStatusCode.OK, cover.status)
        assertEquals(HttpStatusCode.BadRequest, internal.status)
        assertEquals(listOf("https://static.metron.cloud/media/issue/absolute-batman-1.jpg"), imageRequests)
    }

    private fun HttpStatusCode.isSuccessStatus() = value in 200..299

    private inline fun <reified T> io.ktor.client.request.HttpRequestBuilder.json(body: T) {
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    private companion object {
        const val OWNER_TOKEN = "google-id-token-owner"
        const val FRIEND_TOKEN = "google-id-token-friend"
        const val STRANGER_TOKEN = "google-id-token-stranger"
        const val WEB_ORIGIN = "http://localhost:8081"

        /** Absolute Batman #1: UPC-A plus its 5-digit add-on. */
        const val ABSOLUTE_BATMAN_1 = "75960609558200111"
    }

    @Test
    fun testWithTheDatabaseGoneTheServerSaysItsDownAndGivesNothingAway() {
        // Given: a database of its own, so taking it away breaks no other test
        val (database, drop) = TestDatabase.disposable()
        config = config.copy(database = database)
        longbox {
            val token = signIn()
            assertEquals(HttpStatusCode.OK, client.get("/healthz").status)

            // When
            drop()
            val health = client.get("/healthz")
            val library = api(token).get("$API_V1/collection")

            // Then: the apps go offline on the first, and the second says nothing about why
            assertEquals(HttpStatusCode.ServiceUnavailable, health.status)
            assertEquals(HttpStatusCode.InternalServerError, library.status)
            assertEquals(ApplicationErrorDto("internal", "Something went wrong"), library.body<ApplicationErrorDto>())
        }
    }
}
