package com.guturner.longbox.server

import com.guturner.longbox.contract.collecting.dtos.CollectionResponse
import com.guturner.longbox.contract.collecting.dtos.ComicBookCollectionEntryDto
import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.scanning.dtos.ScanRequest
import com.guturner.longbox.contract.session.dtos.GoogleSignInRequest
import com.guturner.longbox.contract.session.dtos.TokenResponse
import com.guturner.longbox.contract.sorting.dtos.ContainerDto
import com.guturner.longbox.contract.sorting.dtos.ContainerListResponse
import com.guturner.longbox.contract.sorting.dtos.CreateContainerRequest
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.monitoring.entities.ApiLimit
import com.guturner.longbox.server.common.AppConfig
import com.guturner.longbox.server.common.AuthConfig
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.common.GoogleClientConfig
import com.guturner.longbox.server.common.IntegrationsConfig
import com.guturner.longbox.server.common.MetronConfig
import com.guturner.longbox.server.common.ProviderSettings
import com.guturner.longbox.server.common.prepare
import com.guturner.longbox.server.common.update
import com.guturner.longbox.server.session.entities.VerifiedGoogleUser
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.call.body
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * The whole server, [module] exactly as `main` wires it, on a real, migrated Postgres: what every route test talks to,
 * over HTTP, as the apps do. Only what's outside the server is stood in for, and at its protocol, so the real clients,
 * caches and mappers run too. Set the stand-ins up before the first request, or change them midway.
 *
 * Tests arrange what they need through the API where they can. [db] is for what it can't do, such as a comic scanned
 * and filed long ago.
 */
class ServerUnderTest internal constructor(
    private val engine: ApplicationTestBuilder,
    val config: AppConfig,
    val db: Database,
    val outside: StandIns,
) {
    val metron: FakeMetron get() = outside.metron
    val comicVine: FakeComicVine get() = outside.comicVine
    val ebay: FakeEbay get() = outside.ebay
    val covers: FakeCoverHost get() = outside.covers

    /** A client with nothing added: no JSON, no session. */
    val client: HttpClient get() = engine.client

    fun createClient(configure: HttpClientConfig<*>.() -> Unit): HttpClient = engine.createClient(configure)

    /** A client that sends and reads JSON like the apps do; with [accessToken], every request is signed in as a native app. */
    fun jsonClient(accessToken: String? = null): HttpClient = createClient {
        install(ContentNegotiation) { json(apiJson) }
        if (accessToken != null) defaultRequest { bearerAuth(accessToken) }
    }

    suspend fun signIn(googleToken: String = StandIns.OWNER_GOOGLE_TOKEN): TokenResponse =
        jsonClient().post("$API_V1/auth/google") { jsonBody(GoogleSignInRequest(googleToken, client = "native")) }.body()

    /** One more device signed in to the owner's account, or [googleToken]'s. */
    suspend fun signedIn(googleToken: String = StandIns.OWNER_GOOGLE_TOKEN): HttpClient = jsonClient(signIn(googleToken).accessToken)

    /** A comic already in the owner's library, looked up and filed long ago, in [container] if given; returns its entry's id. */
    suspend fun givenComic(container: ContainerDto? = null): String {
        val id = UUID.randomUUID()
        val owner = db.userId(StandIns.OWNER_EMAIL)
        if (rowsAdded == 0) db.givenCatalogIssue(Fixtures.comicBook(id = 1))
        db.transaction {
            prepare(
                "insert into collection_entry (id, user_id, scanned_code, status, issue_id, container_id) values (?, ?, ?, ?, 1, ?)",
                id,
                owner,
                "%012d".format(rowsAdded++), // its own barcode, so it isn't another copy of one already there
                if (container == null || container.kind == "STACK") "IN_STACK" else "IN_BOX",
                container?.let { UUID.fromString(it.id) },
            ).update()
        }
        return id.toString()
    }

    private var rowsAdded = 0

    /** Has the database turn away every change to [tables], as a full disk or a failover does. Needs a breakable server. */
    suspend fun refuseWritesTo(vararg tables: String) = db.transaction {
        createStatement().use { sql ->
            sql.execute(
                "create function refuse() returns trigger language plpgsql as 'begin raise exception ''could not extend file at /var/lib/postgresql''; end'",
            )
            tables.forEach { sql.execute("create trigger refuse before insert or update or delete on $it for each statement execute function refuse()") }
        }
    }

    /** Has every query of [table] fail. Needs a breakable server. */
    suspend fun loseTable(table: String) = db.transaction {
        createStatement().use { it.execute("alter table $table rename to lost_$table") }
        Unit
    }
}

/** What the server reaches outside itself, stood in for. */
class StandIns {
    val metron = FakeMetron()
    val comicVine = FakeComicVine()
    val ebay = FakeEbay()
    val googleSignIn = FakeGoogleSignIn()
    val covers = FakeCoverHost()

    /** Knows the server's owner, a second allowed account, and one that's genuine but not on the server's allow-list. */
    val google = FakeGoogleIdentityVerifier().apply {
        identities[OWNER_GOOGLE_TOKEN] = VerifiedGoogleUser("google-sub-owner", OWNER_EMAIL, "Guy")
        identities[FRIEND_GOOGLE_TOKEN] = VerifiedGoogleUser("google-sub-friend", FRIEND_EMAIL, "Friend")
        identities[STRANGER_GOOGLE_TOKEN] = VerifiedGoogleUser("google-sub-stranger", "stranger@example.com", null)
    }

    /**
     * The server's clock; real time while null. Move it on to let time pass. The scan queue also goes by the
     * database's clock, so scans wait while this is set to the past.
     */
    @Volatile
    var now: Instant? = null

    internal fun asOutsideServices() = OutsideServices(
        googleIdentity = { google },
        googleHttp = googleSignIn::httpClient,
        metronHttp = metron::httpClient,
        comicVineHttp = comicVine::httpClient,
        ebayHttp = ebay::httpClient,
        imageHttp = covers::httpClient,
        clock = { now ?: Instant.now() },
    )

    companion object {
        const val OWNER_EMAIL = "guy@example.com"
        const val FRIEND_EMAIL = "friend@example.com"
        const val OWNER_GOOGLE_TOKEN = "google-id-token-owner"
        const val FRIEND_GOOGLE_TOKEN = "google-id-token-friend"
        const val STRANGER_GOOGLE_TOKEN = "google-id-token-stranger"
    }
}

/** The CDNs covers come from: what they're asked for, and what they [answer]; a small JPEG by default. */
class FakeCoverHost {
    val requests = CopyOnWriteArrayList<HttpRequestData>()

    @Volatile
    var answer: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
        { respond(JPEG_BYTES, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "image/jpeg")) }

    fun httpClient() = HttpClient(
        MockEngine { request ->
            requests += request
            answer(this, request)
        },
    )

    companion object {
        val JPEG_BYTES = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4)
    }
}

/**
 * Runs [test] against a fresh server on an empty database, with Metron's keys and nobody else's; [configure] changes
 * its settings. With [breakable], the database is this test's own, to take apart. Skipped when there's no database.
 */
fun longboxServer(
    configure: (AppConfig) -> AppConfig = { it },
    breakable: Boolean = false,
    test: suspend ServerUnderTest.() -> Unit,
) {
    val (database, db, dispose) = if (breakable) TestDatabase.breakable() else Triple(TestDatabase.cleanConfig(), TestDatabase.clean(), {})
    val outside = StandIns()
    val config = configure(
        AppConfig(
            port = 0,
            database = database,
            metron = MetronConfig("guy", "s3cret", "Longbox/test", requestsPerMinute = 18, requestsPerDay = 4_500),
            ebay = null,
            comicVine = null,
            integrations = IntegrationsConfig(UNHURRIED),
            auth = AuthConfig(
                googleClientIds = listOf("android-client"),
                allowedEmails = listOf(StandIns.OWNER_EMAIL, StandIns.FRIEND_EMAIL),
                googleClient = GoogleClientConfig("web-client", "web-secret"),
            ),
            allowedWebOrigins = emptyList(),
            behindProxy = true,
        ),
    )
    try {
        testApplication {
            application { module(config, outside.asOutsideServices()) }
            ServerUnderTest(this, config, db, outside).test()
        }
    } finally {
        dispose()
    }
}

/** [FakeMetron] has no rate limit, so requests needn't be spread over minutes as they are for the real one. */
val UNHURRIED = mapOf(IntegrationId.METRON to ProviderSettings(limits = listOf(ApiLimit("burst", 10_000, 60, warnAt = 9_000, blockAt = 10_000))))

/** Same settings as Application.module, so tests see the wire format clients do. */
val apiJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

/** Sends [body] as JSON, typed so the serializer for [T] is used. */
inline fun <reified T> HttpRequestBuilder.jsonBody(body: T) {
    contentType(ContentType.Application.Json)
    setBody(body)
}

suspend fun HttpClient.scan(
    code: String = ABSOLUTE_BATMAN_1,
    clientMutationId: String? = null,
): HttpResponse = post("$API_V1/collection/scans") { jsonBody(ScanRequest(code.take(12), code.drop(12), clientMutationId)) }

suspend fun HttpClient.library(): List<ComicBookCollectionEntryDto> = get("$API_V1/collection").body<CollectionResponse>().entries

/** The library once the background scan worker, which runs on its own as it does in production, has looked every scan up. */
suspend fun HttpClient.libraryOnceLookedUp(): List<ComicBookCollectionEntryDto> {
    val started = TimeSource.Monotonic.markNow()
    while (started.elapsedNow() < 20.seconds) {
        val entries = library()
        if (entries.isNotEmpty() && entries.none { it.state == "PENDING" }) return entries
        delay(20)
    }
    error("The scan worker never looked the scans up")
}

suspend fun HttpClient.givenContainer(
    name: String = "Container",
    kind: String = "STACK",
): ContainerDto = post("$API_V1/containers") { jsonBody(CreateContainerRequest(name, kind)) }.body()

suspend fun HttpClient.containers(): List<ContainerDto> = get("$API_V1/containers").body<ContainerListResponse>().containers

/** Absolute Batman #1: UPC-A plus its 5-digit add-on. */
const val ABSOLUTE_BATMAN_1 = "75960609558200111"
