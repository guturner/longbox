package com.guturner.longbox.ui

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.network.ktor3.KtorNetworkFetcherFactory
import com.guturner.longbox.data.collecting.repositories.LongboxApiComicBookAliasRepository
import com.guturner.longbox.data.collecting.repositories.LongboxApiComicBookCatalogRepository
import com.guturner.longbox.data.collecting.repositories.LongboxApiComicBookCatalogSearchRepository
import com.guturner.longbox.data.collecting.repositories.LongboxApiComicBookCollectionLinkRepository
import com.guturner.longbox.data.collecting.repositories.OfflineFirstComicBookCollectionRepository
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.constants.LocalStoreKeys
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.data.common.stores.KeyValueStore
import com.guturner.longbox.data.marketplace.EbayMarketplaceLinks
import com.guturner.longbox.data.marketplace.LongboxApiMarketplaceRepository
import com.guturner.longbox.data.marketplace.LongboxApiPreferredSellerRepository
import com.guturner.longbox.data.monitoring.repositories.LongboxApiUsageRepository
import com.guturner.longbox.data.pulling.repositories.OfflineFirstPullListRepository
import com.guturner.longbox.data.session.repositories.LongboxApiSessionRepository
import com.guturner.longbox.data.sorting.repositories.OfflineFirstContainerRepository
import com.guturner.longbox.data.tagging.repositories.OfflineFirstUserStoryArcRepository
import com.guturner.longbox.domain.collecting.entities.Clock
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogSearchRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionLinkRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.collecting.usecases.LookupComicBookCreatorInCatalogUseCase
import com.guturner.longbox.domain.collecting.usecases.LookupComicBookInCatalogUseCase
import com.guturner.longbox.domain.collecting.usecases.LookupStoryArcInCatalogUseCase
import com.guturner.longbox.domain.collecting.usecases.ObservePendingScansUseCase
import com.guturner.longbox.domain.collecting.usecases.RefreshComicBookCollectionUseCase
import com.guturner.longbox.domain.collecting.usecases.RemoveComicBookFromCollectionUseCase
import com.guturner.longbox.domain.collecting.usecases.RemoveFailedLookupsUseCase
import com.guturner.longbox.domain.collecting.usecases.SaveComicBookAliasUseCase
import com.guturner.longbox.domain.collecting.usecases.ToggleUserStoryArcUseCase
import com.guturner.longbox.domain.logging.entities.AppLogger
import com.guturner.longbox.domain.marketplace.repositories.ComicBookMarketplaceLinkRepository
import com.guturner.longbox.domain.marketplace.repositories.PreferredSellerRepository
import com.guturner.longbox.domain.marketplace.usecases.FindOnMarketplaceUseCase
import com.guturner.longbox.domain.marketplace.usecases.PriceCheckComicBookUseCase
import com.guturner.longbox.domain.pulling.repositories.PullListRepository
import com.guturner.longbox.domain.pulling.usecases.LookupWeeklyPullListUseCase
import com.guturner.longbox.domain.pulling.usecases.StreamWeeklyReleasesUseCase
import com.guturner.longbox.domain.scanning.usecases.CheckComicBookOwnershipUseCase
import com.guturner.longbox.domain.scanning.usecases.QueueComicBookScanUseCase
import com.guturner.longbox.domain.session.repositories.SessionRepository
import com.guturner.longbox.domain.session.repositories.SyncRepository
import com.guturner.longbox.domain.sorting.entities.StoryArcAliases
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository
import com.guturner.longbox.domain.sorting.usecases.CheckContainerRoomUseCase
import com.guturner.longbox.domain.sorting.usecases.SaveComicBookDividerUseCase
import com.guturner.longbox.domain.sorting.usecases.ViewComicBookCollectionUseCase
import com.guturner.longbox.domain.tagging.repositories.UserStoryArcRepository
import com.guturner.longbox.domain.tagging.usecases.SaveUserStoryArcUseCase
import com.guturner.longbox.ui.components.CoverSize
import com.guturner.longbox.ui.sorting.ShelfZoom
import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Client composition root (manual constructor injection). Each app module builds one of these
 * with its own HTTP engine, token storage and base URL; nothing else references :shared:data.
 */
class AppGraph(
    engine: HttpClientEngine,
    baseUrl: String,
    transport: SessionTransport,
    private val localStore: KeyValueStore,
    private val appScope: CoroutineScope,
    val clock: Clock,
    val nowMillis: () -> Long,
) {
    private val api = LongboxApiClient(engine, baseUrl, transport)

    /** Draws covers through [LongboxApiClient.newImageHttpClient], so web covers survive an expired session. */
    internal fun newImageLoader(context: PlatformContext): ImageLoader {
        val httpClient = api.newImageHttpClient()
        return ImageLoader.Builder(context)
            .components { add(KtorNetworkFetcherFactory(httpClient = { httpClient })) }
            .build()
    }

    private val coverSizeState = MutableStateFlow(CoverSize.MEDIUM)
    internal val coverSize: StateFlow<CoverSize> = coverSizeState.asStateFlow()

    private val themeModeState = MutableStateFlow(ThemeMode.SYSTEM)
    internal val themeMode: StateFlow<ThemeMode> = themeModeState.asStateFlow()

    private val shelfZoomState = MutableStateFlow(ShelfZoom.DEFAULT)
    internal val shelfZoom: StateFlow<ShelfZoom> = shelfZoomState.asStateFlow()

    init {
        AppLogger.nowMillis = nowMillis
        appScope.launch {
            localStore.read(LocalStoreKeys.COVER_SIZE)
                ?.let { name -> CoverSize.entries.find { it.name == name } }
                ?.let { coverSizeState.value = it }
            localStore.read(LocalStoreKeys.THEME_MODE)
                ?.let { name -> ThemeMode.entries.find { it.name == name } }
                ?.let { themeModeState.value = it }
            localStore.read(LocalStoreKeys.SHELF_ZOOM)
                ?.let { name -> ShelfZoom.entries.find { it.name == name } }
                ?.let { shelfZoomState.value = it }
        }
    }

    internal fun setCoverSize(size: CoverSize) {
        coverSizeState.value = size
        appScope.launch { localStore.write(LocalStoreKeys.COVER_SIZE, size.name) }
    }

    internal fun setShelfZoom(zoom: ShelfZoom) {
        shelfZoomState.value = zoom
        appScope.launch { localStore.write(LocalStoreKeys.SHELF_ZOOM, zoom.name) }
    }

    internal fun setThemeMode(mode: ThemeMode) {
        themeModeState.value = mode
        appScope.launch { localStore.write(LocalStoreKeys.THEME_MODE, mode.name) }
    }

    private val offlineFirst = OfflineFirstComicBookCollectionRepository(api, localStore, appScope, nowMillis)
    val collectionRepository: ComicBookCollectionRepository = offlineFirst
    val syncRepository: SyncRepository = offlineFirst
    val containerRepository: ContainerRepository = OfflineFirstContainerRepository(api, localStore, appScope, nowMillis)
    private val comicBookCatalogRepository = LongboxApiComicBookCatalogRepository(api, offlineFirst)
    val catalogSearchRepository: ComicBookCatalogSearchRepository = LongboxApiComicBookCatalogSearchRepository(api)

    /** Scans Metron couldn't match, linked to their comic by hand (FIX-93). */
    val collectionLinkRepository: ComicBookCollectionLinkRepository = LongboxApiComicBookCollectionLinkRepository(api, offlineFirst)

    /** The server's outside API usage, for the API Monitor (FEAT-40). */
    val apiUsageRepository = LongboxApiUsageRepository(api)

    /** The user's own titles and issue numbers for their comics, to sort and search by (FEAT-48). */
    val saveComicBookAlias = SaveComicBookAliasUseCase(LongboxApiComicBookAliasRepository(api, offlineFirst))
    val sessionRepository: SessionRepository = LongboxApiSessionRepository(api, transport)

    val viewComicBookCollection = ViewComicBookCollectionUseCase(collectionRepository)
    val removeComicBookFromCollection = RemoveComicBookFromCollectionUseCase(collectionRepository)

    /** The Android status bar's pending scan count and its Remove All (FEAT-39). */
    val observePendingScans = ObservePendingScansUseCase(collectionRepository)
    val removeFailedLookups = RemoveFailedLookupsUseCase(collectionRepository)
    val queueComicBookScan = QueueComicBookScanUseCase(offlineFirst)
    val checkComicBookOwnership = CheckComicBookOwnershipUseCase(collectionRepository)
    val checkContainerRoom = CheckContainerRoomUseCase(collectionRepository, containerRepository)

    /** Adds and changes the dividers in a box (FEAT-47). */
    val saveComicBookDivider = SaveComicBookDividerUseCase(containerRepository, checkContainerRoom)
    val lookupComicBookInCatalog = LookupComicBookInCatalogUseCase(comicBookCatalogRepository)
    val lookupComicBookCreatorInCatalog = LookupComicBookCreatorInCatalogUseCase(comicBookCatalogRepository)
    val lookupStoryArcInCatalog = LookupStoryArcInCatalogUseCase(comicBookCatalogRepository)
    val lookupWeeklyPullList = LookupWeeklyPullListUseCase(comicBookCatalogRepository, clock)
    val streamWeeklyReleases = StreamWeeklyReleasesUseCase(comicBookCatalogRepository)
    val pullList: PullListRepository = OfflineFirstPullListRepository(api, localStore, appScope)

    /** Where "Find on eBay" and the sold-listings link go (FEAT-42). Plain links: no eBay keys needed. */
    val marketplaceLinks: ComicBookMarketplaceLinkRepository = EbayMarketplaceLinks()

    /** Price Check's live listings come through the server, which holds the eBay keys (FEAT-42). */
    private val marketplaceRepository = LongboxApiMarketplaceRepository(api)
    val priceCheckComicBook = PriceCheckComicBookUseCase(marketplaceRepository)

    /** Find on eBay on the pull list: tries the account's preferred sellers first, in order (FEAT-42). */
    val findOnMarketplace = FindOnMarketplaceUseCase(marketplaceRepository, marketplaceLinks)

    /** Settings → Marketplace: preferred eBay sellers for Find on eBay, kept on the server for every device (FEAT-42). */
    val preferredSellerRepository: PreferredSellerRepository = LongboxApiPreferredSellerRepository(api)
    val userStoryArcRepository: UserStoryArcRepository = OfflineFirstUserStoryArcRepository(api, localStore, appScope)
    val saveUserStoryArc = SaveUserStoryArcUseCase(userStoryArcRepository)
    val toggleUserStoryArc = ToggleUserStoryArcUseCase(userStoryArcRepository, collectionRepository)

    /** Also fetches the arcs list again, which the server tops up with the comics' catalog arcs (FEAT-46). */
    val refreshComicBookCollection = RefreshComicBookCollectionUseCase(collectionRepository, userStoryArcRepository)

    /** The user's arc aliases, for sorting and searching comics by them (FEAT-46). */
    val arcAliases: Flow<StoryArcAliases> = userStoryArcRepository.observeArcs().map { StoryArcAliases.of(it) }
}
