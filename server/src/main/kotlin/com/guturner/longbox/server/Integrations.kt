package com.guturner.longbox.server

import com.guturner.longbox.domain.collecting.repositories.IssueDetailsRepository
import com.guturner.longbox.domain.collecting.repositories.StoryArcCatalogRepository
import com.guturner.longbox.domain.collecting.usecases.EnrichComicBooksUseCase
import com.guturner.longbox.domain.collecting.usecases.FindStoryArcUseCase
import com.guturner.longbox.domain.collecting.usecases.SearchStoryArcsUseCase
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.debugging.constants.IntegrationStatus
import com.guturner.longbox.domain.debugging.entities.IntegrationDiagnostics
import com.guturner.longbox.domain.marketplace.repositories.ComicBookMarketplaceRepository
import com.guturner.longbox.domain.marketplace.repositories.MarketplaceSellerRepository
import com.guturner.longbox.domain.monitoring.entities.ApiLimit
import com.guturner.longbox.server.collecting.clients.comicvine.ComicVineClient
import com.guturner.longbox.server.collecting.clients.comicvine.ComicVineLimits
import com.guturner.longbox.server.collecting.clients.comicvine.entities.CachedComicVineCatalog
import com.guturner.longbox.server.collecting.clients.metron.MetronClient
import com.guturner.longbox.server.collecting.clients.metron.entities.CachedMetronCatalog
import com.guturner.longbox.server.common.AppConfig
import com.guturner.longbox.server.common.Capability
import com.guturner.longbox.server.common.CredentialGuard
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.common.IntegrationsConfig
import com.guturner.longbox.server.common.IntegrationsConfigException
import com.guturner.longbox.server.common.MonitoredProvider
import com.guturner.longbox.server.common.RateLimiter
import com.guturner.longbox.server.common.rateLimiterFor
import com.guturner.longbox.server.marketplace.clients.ebay.EbayAnalyticsClient
import com.guturner.longbox.server.marketplace.clients.ebay.EbayBrowseClient
import com.guturner.longbox.server.marketplace.clients.ebay.EbayCredentialGuard
import com.guturner.longbox.server.marketplace.clients.ebay.EbayMarketplace
import com.guturner.longbox.server.marketplace.clients.ebay.EbayTokenProvider
import com.guturner.longbox.server.monitoring.persistence.JdbcApiUsageStore
import com.guturner.longbox.server.monitoring.services.ApiUsageService
import org.slf4j.LoggerFactory
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The integrations `integrations.yml` turns on, each put to the jobs it's listed for (FEAT-45). Adding a
 * provider means a client package, a [Provider] entry below with its published [Provider.limits], and a line in
 * [build]'s `when`. Its client counts each request through [ApiUsageService] and, if the provider says how much of its
 * limits is spent, implements `ProviderUsageReporter`; the API Monitor then shows it with nothing more (FEAT-40).
 */
class Integrations(
    /** Metron: barcode lookups, issues, releases and search. Also where other catalogs' ids come from. */
    val catalog: CachedMetronCatalog,
    val enrichComicBooks: EnrichComicBooksUseCase,
    val findStoryArc: FindStoryArcUseCase,
    val searchStoryArcs: SearchStoryArcsUseCase,
    /** The catalog saved arcs should point at: the first story arc provider, or null when arcs are off. */
    val storyArcHome: IntegrationId?,
    val marketplace: ComicBookMarketplaceRepository?,
    val sellerCheck: MarketplaceSellerRepository?,
    /** How long the background refresh waits between lookups, or null when it's off. */
    val refreshPause: Duration?,
    /** Every request to the providers below, counted against their limits for the API Monitor (FEAT-40). */
    val apiUsage: ApiUsageService,
    /** Whether each provider can be used, for debug dumps (#155). */
    val diagnose: () -> List<IntegrationDiagnostics>,
) {
    /** Every provider Longbox knows, and the jobs each can do. */
    enum class Provider(
        val id: IntegrationId,
        val capabilities: Set<Capability>,
        /** Its published limits, by key: (requests, window in seconds, counted per resource). `integrations.yml` may set its own. */
        val published: List<PublishedLimit>,
    ) {
        METRON(
            IntegrationId.METRON,
            setOf(Capability.CATALOG, Capability.STORY_ARCS, Capability.ISSUE_SUMMARIES, Capability.CHARACTERS),
            listOf(PublishedLimit("burst", 20, MINUTE_SECONDS), PublishedLimit("sustained", 5_000, DAY_SECONDS)),
        ),
        COMICVINE(
            IntegrationId.COMICVINE,
            setOf(Capability.STORY_ARCS, Capability.ISSUE_SUMMARIES, Capability.CHARACTERS),
            listOf(PublishedLimit("hourly", 200, HOUR_SECONDS, perResource = true)),
        ),
        EBAY(IntegrationId.EBAY, setOf(Capability.MARKETPLACE), listOf(PublishedLimit("daily", 5_000, DAY_SECONDS))),
        ;

        companion object {
            fun of(id: IntegrationId): Provider? = entries.firstOrNull { it.id == id }
        }
    }

    /** A limit a provider publishes, which Longbox applies when `integrations.yml` doesn't give the provider its own. */
    data class PublishedLimit(
        val key: String,
        val requests: Int,
        val windowSeconds: Long,
        val perResource: Boolean = false,
    ) {
        /** Blocking at [blockAt] (from older settings, kept within the limit), warning at three quarters or sooner. */
        fun limit(blockAt: Int): ApiLimit {
            val block = blockAt.coerceIn(1, requests)
            return ApiLimit(
                key,
                requests,
                windowSeconds,
                warnAt = (requests * WARN_PERCENT / 100).coerceIn(1, block),
                blockAt = block,
                perResource = perResource,
            )
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(Integrations::class.java)
        private const val MINUTE_SECONDS = 60L
        private const val HOUR_SECONDS = 3_600L
        private const val DAY_SECONDS = 86_400L
        private const val WARN_PERCENT = 75

        /**
         * [id]'s limits (FEAT-40): from `integrations.yml` when it lists them, else the provider's published ones, blocking
         * where the older settings (`METRON_REQUESTS_PER_MINUTE`, `requestsPerHour`, `EBAY_REQUESTS_PER_DAY`) said to stop.
         */
        internal fun limitsFor(
            id: IntegrationId,
            config: AppConfig,
            comicVine: ComicVineLimits,
        ): List<ApiLimit> {
            config.integrations.settings(id).limits?.let { return it }
            val provider = Provider.of(id) ?: return emptyList()
            return provider.published.map { published ->
                val blockAt = when (id to published.key) {
                    IntegrationId.METRON to "burst" -> config.metron.requestsPerMinute
                    IntegrationId.METRON to "sustained" -> config.metron.requestsPerDay
                    IntegrationId.COMICVINE to "hourly" -> comicVine.requestsPerHour
                    IntegrationId.EBAY to "daily" -> config.ebay?.requestsPerDay ?: EBAY_DEFAULT_PER_DAY
                    else -> published.requests * DEFAULT_BLOCK_PERCENT / 100
                }
                published.limit(blockAt)
            }
        }

        /** Fails with a message naming the mistake when `integrations.yml` asks for something Longbox can't do. */
        fun validate(config: IntegrationsConfig) {
            config.providers.keys.forEach { known(it, "providers") }
            config.capabilities.forEach { (capability, ids) ->
                ids.forEach { id ->
                    val provider = known(id, "capabilities.${capability.key}")
                    if (capability !in provider.capabilities) {
                        val able = Provider.entries.filter { capability in it.capabilities }.joinToString { it.id.value }
                        throw IntegrationsConfigException("${id.value} can't do ${capability.key}; providers that can: $able")
                    }
                }
            }
            if (config.providersFor(Capability.CATALOG).isEmpty()) {
                throw IntegrationsConfigException("capabilities.catalog needs an enabled provider: Longbox can't look comics up without one")
            }
        }

        private fun known(
            id: IntegrationId,
            where: String,
        ): Provider {
            val known = Provider.entries.joinToString { it.id.value }
            return Provider.of(id) ?: throw IntegrationsConfigException("$where names \"${id.value}\", which Longbox doesn't know; known: $known")
        }

        /** Builds the enabled integrations. A provider without its keys is left out with a warning, like a disabled one. */
        fun build(
            config: AppConfig,
            db: Database,
            outside: OutsideServices = OutsideServices.REAL,
        ): Integrations {
            val integrations = config.integrations
            validate(integrations)

            val apiUsage = ApiUsageService(JdbcApiUsageStore(db), nowMillis = { outside.clock().toEpochMilli() })
            val comicVineSettings = integrations.settings(IntegrationId.COMICVINE)
            val comicVineLimits = ComicVineLimits(
                // A per-resource hourly limit in the file sets the budget; requestsPerHour is the older way to say it.
                requestsPerHour = comicVineSettings.int("requestsPerHour")
                    ?: comicVineSettings.limits?.firstOrNull { it.perResource }?.blockAt?.coerceAtMost(ComicVineLimits.MAX_PER_HOUR)
                    ?: ComicVineLimits().requestsPerHour,
                backgroundRequestsPerHour = comicVineSettings.int("backgroundRequestsPerHour") ?: ComicVineLimits().backgroundRequestsPerHour,
            )
            fun limits(id: IntegrationId) = limitsFor(id, config, comicVineLimits)

            val metronLimits = limits(IntegrationId.METRON)
            // Kept here as well as by the clients, to say in debug dumps which keys were rejected (#155).
            val guards = mutableMapOf(IntegrationId.METRON to CredentialGuard("Metron"))
            val metron = MetronClient(
                config.metron,
                rateLimiterFor(metronLimits),
                http = outside.metronHttp(),
                usage = apiUsage,
                guard = guards.getValue(IntegrationId.METRON),
            )
            val catalog = CachedMetronCatalog(db, metron, now = outside.clock)
            val monitored = mutableListOf(MonitoredProvider(IntegrationId.METRON, metronLimits, reporter = metron))

            val comicVine = config.comicVine?.takeIf { integrations.isEnabled(IntegrationId.COMICVINE) }?.let { comicVineConfig ->
                val comicVineAll = limits(IntegrationId.COMICVINE)
                val (perResource, shared) = comicVineAll.partition { it.perResource }
                monitored += MonitoredProvider(IntegrationId.COMICVINE, comicVineAll, resources = ComicVineClient.RESOURCES)
                CachedComicVineCatalog(
                    db,
                    ComicVineClient(
                        comicVineConfig,
                        comicVineLimits,
                        guard = CredentialGuard("ComicVine").also { guards[IntegrationId.COMICVINE] = it },
                        // ComicVine's own pace, and any limit across all its resources, are shared; the rest each resource's own.
                        pace = rateLimiterFor(shared, pacing = listOf(RateLimiter.Window(COMICVINE_PACE_MILLIS, 1, waits = true))),
                        budget = { rateLimiterFor(perResource) },
                        http = outside.comicVineHttp(),
                        usage = apiUsage,
                    ),
                    crossReferences = catalog,
                    now = outside.clock,
                    answersCharacters = IntegrationId.COMICVINE in integrations.providersFor(Capability.CHARACTERS),
                )
            }

            val ebay = config.ebay?.takeIf { integrations.isEnabled(IntegrationId.EBAY) }?.let { ebayConfig ->
                // One guard for token and search, so a rejected key stops every eBay request until restart.
                val guard = EbayCredentialGuard().also { guards[IntegrationId.EBAY] = it }
                val http = outside.ebayHttp()
                val tokens = EbayTokenProvider(ebayConfig, http, guard, now = outside.clock)
                val ebayLimits = limits(IntegrationId.EBAY)
                // eBay publishes a daily limit only; Longbox also spreads a burst of price checks out.
                val limiter = rateLimiterFor(ebayLimits, pacing = listOf(RateLimiter.Window(RateLimiter.MINUTE, EBAY_REQUESTS_PER_MINUTE, waits = true)))
                monitored += MonitoredProvider(
                    IntegrationId.EBAY,
                    ebayLimits,
                    resources = listOf(EbayBrowseClient.RESOURCE),
                    reporter = EbayAnalyticsClient(ebayConfig, tokens, guard, http),
                )
                EbayMarketplace(EbayBrowseClient(ebayConfig, tokens, limiter, guard, http, usage = apiUsage), now = outside.clock)
            }
            apiUsage.monitor(monitored)

            // Listed but missing its keys: skipped like a disabled provider, with one warning each.
            val available = setOfNotNull(IntegrationId.METRON, comicVine?.source, ebay?.let { IntegrationId.EBAY })
            fun active(capability: Capability): List<IntegrationId> = integrations.providersFor(capability).filter { it in available }
            Capability.entries.forEach { capability ->
                val skipped = integrations.providersFor(capability) - available
                if (skipped.isNotEmpty()) log.warn("{}: skipping {}, which has no keys", capability.key, skipped.joinToString { it.value })
                log.info("{}: {}", capability.key, active(capability).joinToString { it.value }.ifEmpty { "off" })
            }

            fun detailsFor(capability: Capability): List<IssueDetailsRepository> =
                active(capability).map { if (it == IntegrationId.COMICVINE) comicVine!! else catalog }
            val arcCatalogs: List<StoryArcCatalogRepository> =
                active(Capability.STORY_ARCS).map { if (it == IntegrationId.COMICVINE) comicVine!! else catalog }
            // Arcs saved from a catalog that's no longer listed still open, while that catalog is enabled.
            val arcLookups = (arcCatalogs + listOfNotNull(catalog, comicVine)).distinctBy { it.source }
            val marketplace = ebay?.takeIf { active(Capability.MARKETPLACE).isNotEmpty() }
            val enrich = EnrichComicBooksUseCase(detailsFor(Capability.ISSUE_SUMMARIES), detailsFor(Capability.STORY_ARCS), detailsFor(Capability.CHARACTERS))
            // The background refresh runs for ComicVine when a job uses it, at its share of ComicVine's budget. Without
            // it, it still runs while Metron does characters, to fetch issues cached before FEAT-49 again for theirs.
            val refreshesComicVine = enrich.providers.any { it.source == IntegrationId.COMICVINE }
            val metronCharacters = IntegrationId.METRON in active(Capability.CHARACTERS)

            return Integrations(
                catalog = catalog,
                enrichComicBooks = enrich,
                findStoryArc = FindStoryArcUseCase(arcLookups),
                searchStoryArcs = SearchStoryArcsUseCase(arcCatalogs),
                storyArcHome = arcCatalogs.firstOrNull()?.source,
                marketplace = marketplace,
                sellerCheck = marketplace,
                refreshPause = when {
                    refreshesComicVine -> comicVineLimits.backgroundRequestsPerHour.takeIf { it > 0 }?.let { (SECONDS_PER_HOUR / it).seconds }
                    metronCharacters -> METRON_BACKGROUND_PAUSE
                    else -> null
                },
                apiUsage = apiUsage,
                diagnose = {
                    Provider.entries.map { provider ->
                        val rejection = guards[provider.id]?.reason
                        IntegrationDiagnostics(
                            id = provider.id,
                            status = when {
                                !integrations.isEnabled(provider.id) -> IntegrationStatus.OFF
                                provider.id !in available -> IntegrationStatus.NO_KEYS
                                rejection != null -> IntegrationStatus.REJECTED
                                else -> IntegrationStatus.READY
                            },
                            // The clients' own words, such as "HTTP 401", never the provider's answer.
                            detail = rejection,
                            jobs = Capability.entries.filter { provider.id in active(it) }.map { it.key },
                        )
                    }
                },
            )
        }

        /** eBay publishes a daily Browse limit only; this just spreads a burst of price checks out. */
        private const val EBAY_REQUESTS_PER_MINUTE = 60
        private const val EBAY_DEFAULT_PER_DAY = 4_500
        private const val DEFAULT_BLOCK_PERCENT = 90

        /** ComicVine blocks bursts: one request every 1.5 seconds across all of it. */
        private const val COMICVINE_PACE_MILLIS = 1_500L
        private const val SECONDS_PER_HOUR = 3_600

        /** One Metron issue every 30 seconds: 120 an hour, a small share of what Metron allows, for a refresh nobody waits on. */
        internal val METRON_BACKGROUND_PAUSE = 30.seconds
    }
}
