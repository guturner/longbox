package com.guturner.longbox.server

import com.guturner.longbox.contract.common.ApplicationErrorDto
import com.guturner.longbox.contract.common.CSRF_HEADER
import com.guturner.longbox.contract.common.REQUEST_ID_HEADER
import com.guturner.longbox.domain.scanning.usecases.ResolveBarcodeUseCase
import com.guturner.longbox.domain.sorting.entities.StoryArcAliases
import com.guturner.longbox.server.collecting.persistence.JdbcCollectionStore
import com.guturner.longbox.server.collecting.rest.catalogSearchRoutes
import com.guturner.longbox.server.collecting.rest.comicBookCollectionRoutes
import com.guturner.longbox.server.collecting.rest.imageProxyRoutes
import com.guturner.longbox.server.collecting.services.ComicBookCollectionService
import com.guturner.longbox.server.collecting.services.ContainerContentsListeners
import com.guturner.longbox.server.collecting.services.IssueDetailsRefresher
import com.guturner.longbox.server.common.AppConfig
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.debugging.rest.serverDiagnosticsRoutes
import com.guturner.longbox.server.debugging.services.ServerDiagnosticsService
import com.guturner.longbox.server.marketplace.persistence.JdbcPreferredSellerStore
import com.guturner.longbox.server.marketplace.rest.marketplaceRoutes
import com.guturner.longbox.server.marketplace.services.MarketplaceService
import com.guturner.longbox.server.monitoring.rest.apiUsageRoutes
import com.guturner.longbox.server.pulling.persistence.JdbcPullListStore
import com.guturner.longbox.server.pulling.rest.pullListRoutes
import com.guturner.longbox.server.pulling.services.PullListService
import com.guturner.longbox.server.scanning.consumers.ScanComicBookConsumer
import com.guturner.longbox.server.session.clients.google.GoogleOAuthClient
import com.guturner.longbox.server.session.persistence.JdbcAuthStore
import com.guturner.longbox.server.session.persistence.JdbcServerIdentityStore
import com.guturner.longbox.server.session.rest.PublicAddress
import com.guturner.longbox.server.session.rest.authRoutes
import com.guturner.longbox.server.session.rest.browserSignInRoutes
import com.guturner.longbox.server.session.services.BrowserSignInService
import com.guturner.longbox.server.session.services.ServerIdentityService
import com.guturner.longbox.server.session.services.TokenService
import com.guturner.longbox.server.sorting.persistence.JdbcContainerStore
import com.guturner.longbox.server.sorting.rest.containerRoutes
import com.guturner.longbox.server.sorting.services.ContainerAutoNamer
import com.guturner.longbox.server.sorting.services.ContainerService
import com.guturner.longbox.server.sorting.services.DividerFitter
import com.guturner.longbox.server.tagging.persistence.JdbcUserStoryArcStore
import com.guturner.longbox.server.tagging.rest.userStoryArcRoutes
import com.guturner.longbox.server.tagging.services.StoryArcRelinker
import com.guturner.longbox.server.tagging.services.UserStoryArcService
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.http.content.staticFiles
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.callid.CallId
import io.ktor.server.plugins.callid.callIdMdc
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.plugins.forwardedheaders.XForwardedHeaders
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.path
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import org.slf4j.event.Level
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.time.Duration.Companion.hours

fun main() {
    val config = AppConfig.fromEnvironment()
    embeddedServer(Netty, port = config.port, host = "0.0.0.0") { module(config) }.start(wait = true)
}

/**
 * Composition root. Wiring is explicit constructor injection (as in queuehaven's controllers),
 * so the dependency graph is readable in one place and the inner rings never see a DI framework.
 */
fun Application.module(
    config: AppConfig,
    outside: OutsideServices = OutsideServices.REAL,
) {
    val log = LoggerFactory.getLogger("Longbox")
    log.info("Starting with {}", config.metron) // toString() masks secrets

    val db = Database.connect(config.database)
    val clock = outside.clock
    // Which provider does each job, from integrations.yml (FEAT-45).
    val integrations = Integrations.build(config, db, outside)
    val catalog = integrations.catalog
    val authStore = JdbcAuthStore(db)
    val tokens = TokenService(authStore, outside.googleIdentity(config.auth), config.auth, now = clock)
    val googleClient = outside.googleHttp()
    val browserSignIn = BrowserSignInService(tokens, GoogleOAuthClient(config.auth.googleClient, googleClient), now = clock)
    if (!browserSignIn.isReady) log.warn("Nobody can sign in until GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET are set (docs/SIGN-IN.md)")
    val collectionStore = JdbcCollectionStore(db)
    val containerStore = JdbcContainerStore(db)
    val eventBus = AppEventBus()
    val userStoryArcStore = JdbcUserStoryArcStore(db)
    val storyArcService = UserStoryArcService(userStoryArcStore)
    // Unnamed containers take their name from the titles inside, kept up to date as comics come and go (FEAT-37).
    val arcAliases: suspend (UUID) -> StoryArcAliases = { userId -> StoryArcAliases.of(userStoryArcStore.list(userId)) }
    val autoNamer = ContainerAutoNamer(containerStore, arcAliases, collectionStore::list)
    val worker = ScanComicBookConsumer(collectionStore, ResolveBarcodeUseCase(catalog), eventBus, now = clock, containerContents = autoNamer)
    val collection = ComicBookCollectionService(
        collectionStore,
        worker,
        eventBus,
        now = clock,
        containerAssigner = containerStore,
        // Unnamed boxes rename themselves, and dividers left past the end move up, as comics leave (FEAT-37, FEAT-47).
        containerContents = ContainerContentsListeners(listOf(autoNamer, DividerFitter(containerStore))),
        enrichComicBooks = integrations.enrichComicBooks,
        userStoryArcs = storyArcService,
        catalog = catalog,
    )
    val containerService = ContainerService(containerStore, eventBus, eventBus, now = clock, listEntries = collectionStore::list, arcAliases = arcAliases)
    val pullListService = PullListService(JdbcPullListStore(db), today = { LocalDate.ofInstant(clock(), ZoneId.systemDefault()) })

    val diagnostics = ServerDiagnosticsService(db::diagnose, integrations.diagnose, nowMillis = { clock().toEpochMilli() })

    val imageClient = outside.imageHttp()

    val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    worker.start(background)
    // Outside API usage counts reach the database every half minute, for the API Monitor (FEAT-40).
    integrations.apiUsage.start(background)
    integrations.refreshPause?.let { pause ->
        IssueDetailsRefresher(integrations.enrichComicBooks, collectionStore::collectedComicBooks, pause).start(background)
    }
    integrations.storyArcHome?.let { home ->
        background.launch { runCatching { StoryArcRelinker(userStoryArcStore, catalog, home).relink() }.onFailure { log.warn("Moving saved arcs failed", it) } }
    }
    background.launch {
        while (true) {
            runCatching { authStore.deleteExpired(clock()) }
            kotlinx.coroutines.delay(6.hours)
        }
    }
    monitor.subscribe(ApplicationStopped) {
        // The background jobs finish first (the API usage counts get a last flush), then the pool closes.
        runBlocking { background.coroutineContext.job.cancelAndJoin() }
        imageClient.close()
        googleClient.close()
        db.close()
    }

    if (config.behindProxy) install(XForwardedHeaders)

    install(CallId) {
        // The app's own id for the request when it sends one, so its log and this one can be matched up (#155).
        header(REQUEST_ID_HEADER)
        generate { UUID.randomUUID().toString() }
        // It ends up in the log, so nothing that could pass for another line of it.
        verify { CALL_ID.matches(it) }
    }
    install(CallLogging) {
        level = Level.INFO
        callIdMdc("call-id")
        // Log method, path and status only: never headers, cookies, or bodies (tokens live there).
        format { call -> "${call.request.local.method.value} ${call.request.path()} -> ${call.response.status()?.value}" }
    }
    install(ContentNegotiation) {
        json(
            Json {
                ignoreUnknownKeys = true
                explicitNulls = false
            },
        )
    }
    install(StatusPages) {
        exception<BadRequestException> { call, _ ->
            call.respond(HttpStatusCode.BadRequest, ApplicationErrorDto("bad_request", "Malformed request"))
        }
        exception<Throwable> { call, cause ->
            log.error("Unhandled error", cause)
            call.respond(HttpStatusCode.InternalServerError, ApplicationErrorDto("internal", "Something went wrong"))
        }
    }
    if (config.allowedWebOrigins.isNotEmpty()) {
        // Only needed when the web app is served from a different origin (e.g. local dev server).
        install(CORS) {
            config.allowedWebOrigins.forEach { allowHost(it.substringAfter("://"), schemes = listOf(it.substringBefore("://"))) }
            allowCredentials = true
            allowMethod(HttpMethod.Delete)
            allowHeader(HttpHeaders.ContentType)
            allowHeader(CSRF_HEADER)
            allowHeader(REQUEST_ID_HEADER)
            exposeHeader(REQUEST_ID_HEADER)
        }
    }

    configureSecurity(tokens)

    routing {
        // Clients probe this to decide between online and offline (outbox) mode, so it checks the DB too.
        get("/healthz") {
            if (collectionStore.ping()) {
                call.respond(HttpStatusCode.OK, mapOf("status" to "ok"))
            } else {
                call.respond(HttpStatusCode.ServiceUnavailable, mapOf("status" to "database unavailable"))
            }
        }
        authRoutes(tokens)
        browserSignInRoutes(browserSignIn, ServerIdentityService(JdbcServerIdentityStore(db)), PublicAddress(config.publicUrl, config.behindProxy))
        comicBookCollectionRoutes(collection, catalog, integrations.enrichComicBooks, integrations.findStoryArc)
        catalogSearchRoutes(catalog, integrations.searchStoryArcs)
        containerRoutes(containerService)
        pullListRoutes(pullListService)
        userStoryArcRoutes(storyArcService)
        marketplaceRoutes(MarketplaceService(integrations.marketplace, integrations.sellerCheck, JdbcPreferredSellerStore(db)))
        imageProxyRoutes(imageClient, allowedHosts = IMAGE_HOSTS)
        apiUsageRoutes(integrations.apiUsage)
        serverDiagnosticsRoutes(diagnostics)

        // Serve the built Compose/Wasm web app from the same origin, so cookies can be SameSite=Strict.
        System.getenv("WEB_DIST_DIR")?.let { dir -> staticFiles("/", File(dir)) { default("index.html") } }
    }
}

private val CALL_ID = Regex("[A-Za-z0-9-]{1,64}")

private val IMAGE_HOSTS: Set<String> =
    (System.getenv("IMAGE_HOSTS") ?: "static.metron.cloud,metron.cloud,i.ebayimg.com,comicvine.gamespot.com")
        .split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
