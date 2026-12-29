package com.guturner.longbox.e2e

import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.data.common.entities.StoredTokens
import com.guturner.longbox.data.common.stores.InMemoryKeyValueStore
import com.guturner.longbox.data.common.stores.TokenStore
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.monitoring.entities.ApiLimit
import com.guturner.longbox.server.FakeEbay
import com.guturner.longbox.server.FakeGoogleSignIn
import com.guturner.longbox.server.FakeMetron
import com.guturner.longbox.server.OutsideServices
import com.guturner.longbox.server.TestDatabase
import com.guturner.longbox.server.common.AppConfig
import com.guturner.longbox.server.common.AuthConfig
import com.guturner.longbox.server.common.EbayConfig
import com.guturner.longbox.server.common.GoogleClientConfig
import com.guturner.longbox.server.common.IntegrationsConfig
import com.guturner.longbox.server.common.MetronConfig
import com.guturner.longbox.server.common.ProviderSettings
import com.guturner.longbox.server.module
import com.guturner.longbox.server.session.entities.GoogleIdentityVerifier
import com.guturner.longbox.server.session.entities.VerifiedGoogleUser
import com.guturner.longbox.server.signInAt
import com.guturner.longbox.ui.AppGraph
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.test.assertIs
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * One Longbox: the whole server ([module], as `main` builds it, on a real Postgres) and as many devices as a test
 * signs in, each an [AppClient] with its own outbox and cache, built as an app's AppGraph builds one. Google and Metron are the
 * only stand-ins.
 */
class Longbox(
    /** Reaches the server: the test engine's client, or a real HTTP client for a server on a port. */
    private val server: HttpClient,
    private val baseUrl: String,
    val metron: FakeMetron,
    val ebay: FakeEbay = FakeEbay(),
) {
    /** Where the server answers, for a test that talks to it without an app. */
    val baseUrlForProbe: String get() = baseUrl
    private val scopes = mutableListOf<CoroutineScope>()

    /** A new device, like the Android app or the desktop app, signed in to [account]. */
    suspend fun device(account: String = OWNER): AppClient = roamingDevice(account).app

    /** A device that can leave home, losing the server, and come back: [Device.network] is its connection. */
    suspend fun roamingDevice(
        account: String = OWNER,
        tokens: MemoryTokenStore = MemoryTokenStore(),
        signIn: Boolean = true,
    ): Device {
        // The apps' background work (outbox replay, polling) runs on real threads, as on a phone.
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default).also { scopes += it }
        val network = Network(server)
        val graph = AppClient(
            engine = network.engine,
            baseUrl = baseUrl,
            transport = SessionTransport.Bearer(tokens),
            localStore = InMemoryKeyValueStore(),
            appScope = scope,
            nowMillis = System::currentTimeMillis,
        )
        if (signIn) assertIs<Result.Success<Unit>>(signIn(graph, account))
        return Device(graph, network, tokens)
    }

    /** Signs [app] in to [account] with a browser at home, where the server is. */
    suspend fun signIn(
        app: AppClient,
        account: String,
    ): Result<Unit> = when (val page = app.sessionRepository.startSignIn(SIGNED_IN)) {
        is Result.Failure -> page
        is Result.Success -> app.sessionRepository.finishSignIn(server.signInAt(page.value, googleTokenFor(account)))
    }

    /** What a browser at home brings back from [page], once [account] has signed in on it. */
    suspend fun browse(
        page: String,
        account: String,
    ): String = server.signInAt(page, googleTokenFor(account))

    /** An app that can be pointed at any server, on a device where it was just installed (FIX-103). */
    fun freshInstall(): AppGraph.OnDevice {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default).also { scopes += it }
        return AppGraph.OnDevice(Network(server).engine, MemoryTokenStore(), InMemoryKeyValueStore(), scope, { TODAY }, System::currentTimeMillis)
    }

    /** The whole app's composition root on a device that's signed in to nothing yet, for LongboxApp to show. */
    fun appGraphDevice(): Pair<AppGraph, Network> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default).also { scopes += it }
        val network = Network(server)
        val graph = AppGraph(
            engine = network.engine,
            baseUrl = baseUrl,
            transport = SessionTransport.Bearer(MemoryTokenStore()),
            localStore = InMemoryKeyValueStore(),
            appScope = scope,
            clock = { TODAY },
            nowMillis = System::currentTimeMillis,
        )
        return graph to network
    }

    /** A device's app, its connection to the server, and where it keeps its tokens. */
    data class Device(
        val app: AppClient,
        val network: Network,
        val tokens: MemoryTokenStore,
    ) {
        /**
         * Takes the device out of the server's reach. The app syncs by itself as it opens and after each change, and a
         * sync that has already found the server would go on to send what's scanned next, once it's home. So those
         * finish first: syncs take turns, and the second one asked for here comes after any the app had started.
         */
        suspend fun leaveHome() {
            app.syncRepository.syncNow()
            assertIs<Result.Success<Unit>>(app.syncRepository.syncNow())
            network.isHome = false
        }
    }

    /**
     * A device's way to the server: every request goes through to the real server while [isHome], and fails as it
     * does when the NAS's address doesn't route while roaming.
     */
    class Network(private val server: HttpClient) {
        @Volatile
        var isHome = true

        val engine = MockEngine { request ->
            if (!isHome) throw IOException("No route to host")
            val response = server.request {
                method = request.method
                url(request.url)
                request.headers.forEach { name, values ->
                    if (name != HttpHeaders.ContentType && name != HttpHeaders.ContentLength) headers.appendAll(name, values)
                }
                setBody(request.body)
            }
            traffic +=
                "${request.method.value} ${request.url.encodedPath} ${request.headers[HttpHeaders.Authorization]?.takeLast(6)} -> ${response.status.value}"
            respond(response.readRawBytes(), response.status, response.headers)
        }

        /** Every request this device sent, and what came back. */
        val traffic = java.util.concurrent.CopyOnWriteArrayList<String>()
    }

    fun close() = scopes.forEach { it.cancel() }

    companion object {
        const val SIGNED_IN = "longbox://signed-in"
        const val OWNER = "guy@example.com"
        const val FRIEND = "friend@example.com"
        val TODAY = CalendarDate.parse("2026-12-20")!!

        /** Absolute Batman #1 (UPC-A and its 5-digit add-on), which [FakeMetron] knows as issue 140000. */
        const val ABSOLUTE_BATMAN_UPC = "759606095582"
        const val ABSOLUTE_BATMAN_ADD_ON = "00111"
        const val ABSOLUTE_BATMAN_ID = 140_000L

        val ZOO = FakeMetron.Arc(501, "The Zoo", "Bruce Wayne, without the fortune.")
        val COURT_OF_OWLS = FakeMetron.Arc(502, "Court of Owls", "Gotham's oldest secret.")

        /** Batman #1 (2011), the first of Court of Owls. */
        const val BATMAN_UPC = "761941373065"
        const val BATMAN_1_ID = 150_000L

        /** The Amazing Spider-Man #1, a Marvel book released next week. */
        const val SPIDER_MAN_UPC = "071486024989"
        const val SPIDER_MAN_1_ID = 160_000L

        /**
         * What [FakeMetron] knows: Absolute Batman out this week (Wednesday 23 December, as of [TODAY]), Batman last
         * week, and a Marvel book next week.
         */
        val CATALOG = listOf(
            FakeMetron.Issue(
                ABSOLUTE_BATMAN_ID,
                ABSOLUTE_BATMAN_UPC + ABSOLUTE_BATMAN_ADD_ON,
                "Absolute Batman",
                "1",
                storeDate = "2026-12-23",
                summary = "A Batman with nothing but his wits.",
                arcs = listOf(ZOO),
                characters = listOf("Batman", "Alfred Pennyworth"),
            ),
            FakeMetron.Issue(
                ABSOLUTE_BATMAN_ID + 1,
                ABSOLUTE_BATMAN_UPC + "00211",
                "Absolute Batman",
                "2",
                storeDate = "2026-12-23",
                arcs = listOf(ZOO),
                characters = listOf("Batman"),
            ),
            FakeMetron.Issue(
                BATMAN_1_ID, BATMAN_UPC + "00111", "Batman", "1", seriesId = 9001, storeDate = "2026-12-16",
                summary = "Bruce Wayne learns of the Court.", arcs = listOf(COURT_OF_OWLS), characters = listOf("Batman", "Dick Grayson"),
            ),
            FakeMetron.Issue(
                SPIDER_MAN_1_ID,
                SPIDER_MAN_UPC + "00111",
                "The Amazing Spider-Man",
                "1",
                seriesId = 9100,
                storeDate = "2026-12-30",
                publisher = "Marvel",
                characters = listOf("Spider-Man"),
            ),
        )

        private fun googleTokenFor(account: String) = "google-id-token:$account"

        private val google = GoogleIdentityVerifier { token ->
            token.removePrefix("google-id-token:").takeIf { it != token }?.let { VerifiedGoogleUser("sub-$it", it, it.substringBefore('@')) }
        }

        private fun config(accessTokenTtlSeconds: Long) = AppConfig(
            port = 0,
            database = TestDatabase.cleanConfig(),
            metron = MetronConfig("guy", "s3cret", "Longbox/e2e", requestsPerMinute = 18, requestsPerDay = 4_500),
            ebay = EbayConfig("ebay-client", "ebay-secret", "EBAY_US", requestsPerDay = 5_000, sandbox = false),
            comicVine = null,
            // FakeMetron has no rate limit, so the server needn't hold requests back as it does for the real one (20 a
            // minute): a journey makes more than that, and held-back requests outlast the apps' 10-second read timeout.
            integrations = IntegrationsConfig(
                providers = mapOf(
                    IntegrationId.METRON to ProviderSettings(limits = listOf(ApiLimit("burst", 10_000, 60, warnAt = 9_000, blockAt = 10_000))),
                ),
            ),
            auth = AuthConfig(
                listOf("web-client"),
                listOf(OWNER, FRIEND),
                accessTokenTtlSeconds = accessTokenTtlSeconds,
                googleClient = GoogleClientConfig("web-client", "web-secret"),
            ),
            allowedWebOrigins = emptyList(),
            behindProxy = false,
        )

        /** Runs [test] against a fresh Longbox, with an empty database, in Ktor's test engine. */
        fun run(
            accessTokenTtlSeconds: Long = 15 * 60,
            test: suspend Longbox.() -> Unit,
        ) = testApplication {
            val metron = FakeMetron().apply { issues += CATALOG }
            val config = config(accessTokenTtlSeconds)
            val ebay = FakeEbay()
            application {
                module(config, OutsideServices({ google }, FakeGoogleSignIn()::httpClient, metronHttp = metron::httpClient, ebayHttp = ebay::httpClient))
            }
            val longbox = Longbox(createClient { followRedirects = false }, "http://localhost", metron, ebay)
            try {
                longbox.test()
            } finally {
                longbox.close()
            }
        }

        /**
         * Runs [test] against a fresh Longbox served on a port on this machine, over real HTTP, as the NAS serves it.
         * For the screens: Compose's test runner keeps its own thread, so the test doesn't block a server engine.
         */
        fun serve(test: Longbox.() -> Unit) {
            val metron = FakeMetron().apply { issues += CATALOG }
            val config = config(15 * 60)
            val ebay = FakeEbay()
            val server = embeddedServer(Netty, port = 0, host = "127.0.0.1") {
                module(config, OutsideServices({ google }, FakeGoogleSignIn()::httpClient, metronHttp = metron::httpClient, ebayHttp = ebay::httpClient))
            }.start()
            val port = runBlocking { server.engine.resolvedConnectors().single().port }
            val http = HttpClient(OkHttp) { followRedirects = false }
            val longbox = Longbox(http, "http://127.0.0.1:$port", metron, ebay)
            try {
                longbox.test()
            } finally {
                longbox.close()
                http.close()
                server.stop(0, 0)
            }
        }
    }
}

/** This device's collection once its changes are with the server and every scan has been looked up. */
suspend fun AppClient.settledCollection(): List<ComicBookCollectionEntry> = eventually {
    collectionRepository.refreshComicBookCollection()
    collectionRepository.observeComicBookCollectionEntries().first()
        .takeIf { entries -> entries.none { it.state == ComicBookCollectionEntryLifecycleState.PENDING || it.isQueuedOnDevice } }
        ?.takeIf { syncRepository.state.value.pendingChanges == 0 }
}

/** Polls [block] on real time, which the background work runs on, until it returns non-null. */
suspend fun <T : Any> eventually(
    within: Duration = 45.seconds, // generous: CI machines are slow, and it returns as soon as it holds
    block: suspend () -> T?,
): T {
    val started = TimeSource.Monotonic.markNow()
    while (true) {
        block()?.let { return it }
        check(started.elapsedNow() < within) { "Still not true after $within" }
        withContext(Dispatchers.Default) { delay(100) }
    }
}

/** Tokens kept in memory, as the Keystore and Credential Manager keep them on a device. */
class MemoryTokenStore : TokenStore {
    @Volatile
    private var tokens: StoredTokens? = null

    override suspend fun load() = tokens

    override suspend fun save(tokens: StoredTokens) {
        this.tokens = tokens
    }

    override suspend fun clear() {
        tokens = null
    }
}
