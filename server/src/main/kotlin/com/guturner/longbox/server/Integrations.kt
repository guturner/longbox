package com.guturner.longbox.server

import com.guturner.longbox.domain.collecting.repositories.IssueDetailsRepository
import com.guturner.longbox.domain.collecting.repositories.StoryArcCatalogRepository
import com.guturner.longbox.domain.collecting.usecases.EnrichComicBooksUseCase
import com.guturner.longbox.domain.collecting.usecases.FindStoryArcUseCase
import com.guturner.longbox.domain.collecting.usecases.SearchStoryArcsUseCase
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.marketplace.repositories.ComicBookMarketplaceRepository
import com.guturner.longbox.domain.marketplace.repositories.MarketplaceSellerRepository
import com.guturner.longbox.server.collecting.clients.comicvine.ComicVineClient
import com.guturner.longbox.server.collecting.clients.comicvine.ComicVineLimits
import com.guturner.longbox.server.collecting.clients.comicvine.entities.CachedComicVineCatalog
import com.guturner.longbox.server.collecting.clients.metron.MetronClient
import com.guturner.longbox.server.collecting.clients.metron.entities.CachedMetronCatalog
import com.guturner.longbox.server.collecting.clients.metron.entities.MetronRateLimiter
import com.guturner.longbox.server.common.AppConfig
import com.guturner.longbox.server.common.Capability
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.common.IntegrationsConfig
import com.guturner.longbox.server.common.IntegrationsConfigException
import com.guturner.longbox.server.marketplace.clients.ebay.EbayBrowseClient
import com.guturner.longbox.server.marketplace.clients.ebay.EbayCredentialGuard
import com.guturner.longbox.server.marketplace.clients.ebay.EbayMarketplace
import com.guturner.longbox.server.marketplace.clients.ebay.EbayTokenProvider
import org.slf4j.LoggerFactory
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The integrations `integrations.yml` turns on, each put to the jobs it's listed for (FEAT-45). Adding a
 * provider means a client package, a [Provider] entry below, and a line in [build]'s `when`.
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
) {
    /** Every provider Longbox knows, and the jobs each can do. */
    enum class Provider(
        val id: IntegrationId,
        val capabilities: Set<Capability>,
    ) {
        METRON(IntegrationId.METRON, setOf(Capability.CATALOG, Capability.STORY_ARCS, Capability.ISSUE_SUMMARIES, Capability.CHARACTERS)),
        COMICVINE(IntegrationId.COMICVINE, setOf(Capability.STORY_ARCS, Capability.ISSUE_SUMMARIES, Capability.CHARACTERS)),
        EBAY(IntegrationId.EBAY, setOf(Capability.MARKETPLACE)),
        ;

        companion object {
            fun of(id: IntegrationId): Provider? = entries.firstOrNull { it.id == id }
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(Integrations::class.java)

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
        ): Integrations {
            val integrations = config.integrations
            validate(integrations)

            val metron = MetronClient(config.metron, MetronRateLimiter(config.metron.requestsPerMinute, config.metron.requestsPerDay))
            val catalog = CachedMetronCatalog(db, metron)

            val comicVineLimits = ComicVineLimits(
                requestsPerHour = integrations.settings(IntegrationId.COMICVINE).int("requestsPerHour") ?: ComicVineLimits().requestsPerHour,
                backgroundRequestsPerHour = integrations.settings(IntegrationId.COMICVINE).int("backgroundRequestsPerHour")
                    ?: ComicVineLimits().backgroundRequestsPerHour,
            )
            val comicVine = config.comicVine?.takeIf { integrations.isEnabled(IntegrationId.COMICVINE) }?.let { comicVineConfig ->
                CachedComicVineCatalog(
                    db,
                    ComicVineClient(comicVineConfig, comicVineLimits),
                    crossReferences = catalog,
                    answersCharacters = IntegrationId.COMICVINE in integrations.providersFor(Capability.CHARACTERS),
                )
            }

            val ebay = config.ebay?.takeIf { integrations.isEnabled(IntegrationId.EBAY) }?.let { ebayConfig ->
                // One guard for token and search, so a rejected key stops every eBay request until restart.
                val guard = EbayCredentialGuard()
                val http = EbayBrowseClient.defaultHttpClient()
                val tokens = EbayTokenProvider(ebayConfig, http, guard)
                EbayMarketplace(EbayBrowseClient(ebayConfig, tokens, MetronRateLimiter(EBAY_REQUESTS_PER_MINUTE, ebayConfig.requestsPerDay), guard, http))
            }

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
            )
        }

        /** eBay publishes a daily Browse limit only; this just spreads a burst of price checks out. */
        private const val EBAY_REQUESTS_PER_MINUTE = 60
        private const val SECONDS_PER_HOUR = 3_600

        /** One Metron issue every 30 seconds: 120 an hour, a small share of what Metron allows, for a refresh nobody waits on. */
        internal val METRON_BACKGROUND_PAUSE = 30.seconds
    }
}
