package com.guturner.longbox.ui

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.network.ktor3.KtorNetworkFetcherFactory
import com.guturner.longbox.data.collecting.repositories.LongboxApiComicBookAliasRepository
import com.guturner.longbox.data.collecting.repositories.LongboxApiComicBookCatalogRepository
import com.guturner.longbox.data.collecting.repositories.LongboxApiComicBookCatalogSearchRepository
import com.guturner.longbox.data.collecting.repositories.LongboxApiComicBookCollectionAddRepository
import com.guturner.longbox.data.collecting.repositories.LongboxApiComicBookCollectionLinkRepository
import com.guturner.longbox.data.collecting.repositories.OfflineFirstComicBookCollectionRepository
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.data.common.stores.KeyValueStore
import com.guturner.longbox.data.common.stores.TokenStore
import com.guturner.longbox.data.debugging.repositories.LongboxApiServerDiagnosticsRepository
import com.guturner.longbox.data.debugging.repositories.ZipDebugDumpRepository
import com.guturner.longbox.data.marketplace.repositories.EbayMarketplaceLinks
import com.guturner.longbox.data.marketplace.repositories.LongboxApiMarketplaceRepository
import com.guturner.longbox.data.marketplace.repositories.LongboxApiPreferredSellerRepository
import com.guturner.longbox.data.monitoring.repositories.LongboxApiUsageRepository
import com.guturner.longbox.data.pulling.repositories.OfflineFirstPullListRepository
import com.guturner.longbox.data.session.repositories.KeyValueStoreServerConnectionRepository
import com.guturner.longbox.data.session.repositories.LongboxApiSessionRepository
import com.guturner.longbox.data.settings.repositories.KeyValueStoreDisplaySettingsRepository
import com.guturner.longbox.data.sorting.repositories.OfflineFirstContainerRepository
import com.guturner.longbox.data.tagging.repositories.OfflineFirstUserStoryArcRepository
import com.guturner.longbox.data.tasking.repositories.CombinedAsyncTaskRepository
import com.guturner.longbox.data.tasking.repositories.InMemoryAsyncTaskHistoryRepository
import com.guturner.longbox.data.tasking.repositories.InMemoryAsyncTaskRunnerRepository
import com.guturner.longbox.domain.collecting.entities.Clock
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogSearchRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionLinkRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.collecting.usecases.AddComicBookToCollectionUseCase
import com.guturner.longbox.domain.collecting.usecases.LinkComicBookUseCase
import com.guturner.longbox.domain.collecting.usecases.LookupComicBookCreatorInCatalogUseCase
import com.guturner.longbox.domain.collecting.usecases.LookupComicBookInCatalogUseCase
import com.guturner.longbox.domain.collecting.usecases.LookupStoryArcInCatalogUseCase
import com.guturner.longbox.domain.collecting.usecases.ObservePendingScansUseCase
import com.guturner.longbox.domain.collecting.usecases.RefreshComicBookCollectionUseCase
import com.guturner.longbox.domain.collecting.usecases.RemoveComicBookFromCollectionUseCase
import com.guturner.longbox.domain.collecting.usecases.RemoveFailedLookupsUseCase
import com.guturner.longbox.domain.collecting.usecases.SaveComicBookAliasUseCase
import com.guturner.longbox.domain.collecting.usecases.ToggleUserStoryArcUseCase
import com.guturner.longbox.domain.collecting.usecases.UnlinkComicBookUseCase
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.debugging.usecases.CreateDebugDumpUseCase
import com.guturner.longbox.domain.logging.entities.AppLogger
import com.guturner.longbox.domain.marketplace.repositories.ComicBookMarketplaceLinkRepository
import com.guturner.longbox.domain.marketplace.repositories.PreferredSellerRepository
import com.guturner.longbox.domain.marketplace.usecases.FindOnMarketplaceUseCase
import com.guturner.longbox.domain.marketplace.usecases.PriceCheckComicBookUseCase
import com.guturner.longbox.domain.marketplace.usecases.SavePreferredSellersUseCase
import com.guturner.longbox.domain.monitoring.repositories.ApiUsageRepository
import com.guturner.longbox.domain.pulling.repositories.PullListRepository
import com.guturner.longbox.domain.pulling.usecases.AddToPullListUseCase
import com.guturner.longbox.domain.pulling.usecases.LookupWeeklyPullListUseCase
import com.guturner.longbox.domain.pulling.usecases.MarkPullListComicUseCase
import com.guturner.longbox.domain.pulling.usecases.RemoveFromPullListUseCase
import com.guturner.longbox.domain.pulling.usecases.StreamWeeklyReleasesUseCase
import com.guturner.longbox.domain.scanning.usecases.CheckComicBookOwnershipUseCase
import com.guturner.longbox.domain.scanning.usecases.QueueComicBookScanUseCase
import com.guturner.longbox.domain.session.repositories.SessionRepository
import com.guturner.longbox.domain.session.repositories.SyncRepository
import com.guturner.longbox.domain.session.usecases.ConnectToServerUseCase
import com.guturner.longbox.domain.session.usecases.FinishSignInUseCase
import com.guturner.longbox.domain.session.usecases.RestoreSessionUseCase
import com.guturner.longbox.domain.session.usecases.SignOutUseCase
import com.guturner.longbox.domain.session.usecases.StartSignInUseCase
import com.guturner.longbox.domain.settings.usecases.ChangeDisplaySettingsUseCase
import com.guturner.longbox.domain.sorting.entities.StoryArcAliases
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository
import com.guturner.longbox.domain.sorting.usecases.ArrangeShelvesUseCase
import com.guturner.longbox.domain.sorting.usecases.CheckContainerRoomUseCase
import com.guturner.longbox.domain.sorting.usecases.CreateContainerUseCase
import com.guturner.longbox.domain.sorting.usecases.DeleteContainerUseCase
import com.guturner.longbox.domain.sorting.usecases.LabelContainerUseCase
import com.guturner.longbox.domain.sorting.usecases.MoveComicBookDividerUseCase
import com.guturner.longbox.domain.sorting.usecases.MoveComicBookToContainerUseCase
import com.guturner.longbox.domain.sorting.usecases.MoveComicBooksToContainerUseCase
import com.guturner.longbox.domain.sorting.usecases.RemoveComicBookDividerUseCase
import com.guturner.longbox.domain.sorting.usecases.RenameContainerUseCase
import com.guturner.longbox.domain.sorting.usecases.SaveComicBookDividerUseCase
import com.guturner.longbox.domain.sorting.usecases.SortContainerUseCase
import com.guturner.longbox.domain.sorting.usecases.SortLibraryUseCase
import com.guturner.longbox.domain.sorting.usecases.TakeComicBookOutOfContainerUseCase
import com.guturner.longbox.domain.sorting.usecases.ViewComicBookCollectionUseCase
import com.guturner.longbox.domain.tagging.repositories.UserStoryArcRepository
import com.guturner.longbox.domain.tagging.usecases.DeleteUserStoryArcUseCase
import com.guturner.longbox.domain.tagging.usecases.SaveUserStoryArcUseCase
import com.guturner.longbox.domain.tagging.usecases.SortUserStoryArcsUseCase
import com.guturner.longbox.domain.tasking.repositories.AsyncTaskHistoryRepository
import com.guturner.longbox.domain.tasking.repositories.AsyncTaskRepository
import com.guturner.longbox.presentation.collecting.views.ComicBookCollectionViewModel
import com.guturner.longbox.presentation.collecting.views.ComicBookDetailViewModel
import com.guturner.longbox.presentation.collecting.views.LinkComicBookViewModel
import com.guturner.longbox.presentation.crediting.views.CreatorViewModel
import com.guturner.longbox.presentation.debugging.views.DebugDumpViewModel
import com.guturner.longbox.presentation.logging.views.LogEntryViewModel
import com.guturner.longbox.presentation.logging.views.LogsViewModel
import com.guturner.longbox.presentation.marketplace.views.PreferredSellersViewModel
import com.guturner.longbox.presentation.marketplace.views.PriceCheckViewModel
import com.guturner.longbox.presentation.monitoring.views.ApiMonitorViewModel
import com.guturner.longbox.presentation.pulling.views.ComicBookReleaseWeekViewModel
import com.guturner.longbox.presentation.pulling.views.PullListBuilderViewModel
import com.guturner.longbox.presentation.pulling.views.PullListViewModel
import com.guturner.longbox.presentation.scanning.constants.ScanMode
import com.guturner.longbox.presentation.scanning.views.ManualCatalogLookupViewModel
import com.guturner.longbox.presentation.scanning.views.ScanViewModel
import com.guturner.longbox.presentation.session.views.ServerConnectionViewModel
import com.guturner.longbox.presentation.session.views.SessionViewModel
import com.guturner.longbox.presentation.settings.views.DisplaySettingsViewModel
import com.guturner.longbox.presentation.sorting.views.ContainerViewModel
import com.guturner.longbox.presentation.sorting.views.StoryArcViewModel
import com.guturner.longbox.presentation.tagging.views.StoryArcBuilderViewModel
import com.guturner.longbox.presentation.tagging.views.UserStoryArcsViewModel
import com.guturner.longbox.presentation.tasking.views.TasksViewModel
import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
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

    init {
        AppLogger.nowMillis = nowMillis
    }

    /** Cover size, light or dark, and shelf zoom: this device's own, by design (see DisplaySettings). */
    private val displaySettingsRepository = KeyValueStoreDisplaySettingsRepository(localStore, appScope)

    /** What the Tasks screen shows (FEAT-52): each repository that works in the background reports its own tasks. */
    private val taskHistory: AsyncTaskHistoryRepository = InMemoryAsyncTaskHistoryRepository(nowMillis)
    private val taskRunner = InMemoryAsyncTaskRunnerRepository(taskHistory, nowMillis)

    private val offlineFirst = OfflineFirstComicBookCollectionRepository(api, localStore, appScope, taskHistory, nowMillis)
    private val collectionRepository: ComicBookCollectionRepository = offlineFirst
    val syncRepository: SyncRepository = offlineFirst
    private val offlineFirstContainers = OfflineFirstContainerRepository(api, localStore, appScope, taskHistory, nowMillis)
    private val containerRepository: ContainerRepository = offlineFirstContainers
    private val comicBookCatalogRepository = LongboxApiComicBookCatalogRepository(api, offlineFirst)
    private val catalogSearchRepository: ComicBookCatalogSearchRepository = LongboxApiComicBookCatalogSearchRepository(api)

    /** Scans Metron couldn't match, linked to their comic by hand (FIX-93). */
    private val collectionLinkRepository: ComicBookCollectionLinkRepository = LongboxApiComicBookCollectionLinkRepository(api, offlineFirst)

    /** Comics added by title and number, with no barcode (FEAT-55). */
    private val addComicBookToCollection = AddComicBookToCollectionUseCase(LongboxApiComicBookCollectionAddRepository(api, offlineFirst))

    /** The server's outside API usage, for the API Monitor (FEAT-40). */
    private val apiUsageRepository: ApiUsageRepository = LongboxApiUsageRepository(api)

    /** Settings → Debug Tools → Debug Dump (#155). */
    private val createDebugDump =
        CreateDebugDumpUseCase(AppLogger.logEntryFlow, apiUsageRepository, LongboxApiServerDiagnosticsRepository(api), ZipDebugDumpRepository(), nowMillis)

    /** The user's own titles and issue numbers for their comics, to sort and search by (FEAT-48). */
    private val saveComicBookAlias = SaveComicBookAliasUseCase(LongboxApiComicBookAliasRepository(api, offlineFirst))
    private val sessionRepository: SessionRepository = LongboxApiSessionRepository(api, transport, localStore)

    private val viewComicBookCollection = ViewComicBookCollectionUseCase(collectionRepository)
    private val removeComicBookFromCollection = RemoveComicBookFromCollectionUseCase(collectionRepository)

    /** The Android status bar's pending scan count and its Remove All (FEAT-39). */
    val observePendingScans = ObservePendingScansUseCase(collectionRepository)
    val removeFailedLookups = RemoveFailedLookupsUseCase(collectionRepository)
    private val queueComicBookScan = QueueComicBookScanUseCase(offlineFirst)
    private val checkComicBookOwnership = CheckComicBookOwnershipUseCase(collectionRepository)
    private val checkContainerRoom = CheckContainerRoomUseCase(collectionRepository, containerRepository)

    /** Adds and changes the dividers in a box (FEAT-47). */
    private val saveComicBookDivider = SaveComicBookDividerUseCase(containerRepository, checkContainerRoom)
    private val lookupComicBookInCatalog = LookupComicBookInCatalogUseCase(comicBookCatalogRepository)
    private val lookupComicBookCreatorInCatalog = LookupComicBookCreatorInCatalogUseCase(comicBookCatalogRepository)
    private val lookupStoryArcInCatalog = LookupStoryArcInCatalogUseCase(comicBookCatalogRepository)
    private val lookupWeeklyPullList = LookupWeeklyPullListUseCase(comicBookCatalogRepository, clock)
    private val streamWeeklyReleases = StreamWeeklyReleasesUseCase(comicBookCatalogRepository)
    private val offlineFirstPullList = OfflineFirstPullListRepository(api, localStore, appScope, taskHistory)
    private val pullList: PullListRepository = offlineFirstPullList
    private val tasks: AsyncTaskRepository = CombinedAsyncTaskRepository(listOf(taskRunner, offlineFirst, offlineFirstPullList, offlineFirstContainers))

    /** Where "Find on eBay" and the sold-listings link go (FEAT-42). Plain links: no eBay keys needed. */
    private val marketplaceLinks: ComicBookMarketplaceLinkRepository = EbayMarketplaceLinks()

    /** Price Check's live listings come through the server, which holds the eBay keys (FEAT-42). */
    private val marketplaceRepository = LongboxApiMarketplaceRepository(api)
    private val priceCheckComicBook = PriceCheckComicBookUseCase(marketplaceRepository)

    /** Find on eBay on the pull list: tries the account's preferred sellers first, in order (FEAT-42). */
    private val findOnMarketplace = FindOnMarketplaceUseCase(marketplaceRepository, marketplaceLinks)

    /** Settings → Marketplace: preferred eBay sellers for Find on eBay, kept on the server for every device (FEAT-42). */
    private val preferredSellerRepository: PreferredSellerRepository = LongboxApiPreferredSellerRepository(api)
    private val userStoryArcRepository: UserStoryArcRepository = OfflineFirstUserStoryArcRepository(api, localStore, appScope)
    private val saveUserStoryArc = SaveUserStoryArcUseCase(userStoryArcRepository)
    private val toggleUserStoryArc = ToggleUserStoryArcUseCase(userStoryArcRepository, collectionRepository)

    /** Also fetches the arcs list again, which the server tops up with the comics' catalog arcs (FEAT-46). */
    private val refreshComicBookCollection = RefreshComicBookCollectionUseCase(collectionRepository, userStoryArcRepository)

    /** The user's arc aliases, for sorting and searching comics by them (FEAT-46). */
    private val arcAliases: Flow<StoryArcAliases> = userStoryArcRepository.observeArcs().map { StoryArcAliases.of(it) }

    // Changes go through use cases; the ViewModels read the repositories, never write to them.
    private val createContainer = CreateContainerUseCase(containerRepository)
    private val moveComicBookToContainer = MoveComicBookToContainerUseCase(containerRepository)
    private val addToPullList = AddToPullListUseCase(pullList)
    private val removeFromPullList = RemoveFromPullListUseCase(pullList)

    // The ViewModels, built here so the screens never see a repository or a use case.

    internal fun newApiMonitorViewModel() = ApiMonitorViewModel(apiUsageRepository)

    internal fun newLogsViewModel() = LogsViewModel(AppLogger.logEntryFlow)

    internal fun newLogEntryViewModel(id: Long) = LogEntryViewModel(id, AppLogger.logEntryFlow)

    internal fun newDebugDumpViewModel() = DebugDumpViewModel(createDebugDump)

    internal fun newTasksViewModel() = TasksViewModel(tasks, taskHistory, syncRepository)

    internal fun newDisplaySettingsViewModel() = DisplaySettingsViewModel(
        displaySettingsRepository,
        ChangeDisplaySettingsUseCase(displaySettingsRepository),
    )

    internal fun newSessionViewModel() = SessionViewModel(
        sessionRepository,
        RestoreSessionUseCase(sessionRepository),
        StartSignInUseCase(sessionRepository),
        FinishSignInUseCase(sessionRepository),
        SignOutUseCase(sessionRepository),
    )

    internal fun newComicBookCollectionViewModel() = ComicBookCollectionViewModel(
        viewComicBookCollection,
        refreshComicBookCollection,
        removeComicBookFromCollection,
        syncRepository,
        containerRepository,
        checkContainerRoom,
        arcAliases,
        saveComicBookDivider,
        moveComicBooksToContainerUseCase = MoveComicBooksToContainerUseCase(containerRepository, taskRunner),
        createContainerUseCase = createContainer,
        takeComicBookOutOfContainerUseCase = TakeComicBookOutOfContainerUseCase(containerRepository),
        sortLibraryUseCase = SortLibraryUseCase(containerRepository),
        sortContainerUseCase = SortContainerUseCase(containerRepository),
        moveComicBookDividerUseCase = MoveComicBookDividerUseCase(containerRepository),
        removeComicBookDividerUseCase = RemoveComicBookDividerUseCase(containerRepository),
    )

    internal fun newContainerViewModel() = ContainerViewModel(
        containerRepository,
        collectionRepository.observeComicBookCollectionEntries(),
        arcAliases,
        createContainerUseCase = createContainer,
        renameContainerUseCase = RenameContainerUseCase(containerRepository),
        deleteContainerUseCase = DeleteContainerUseCase(containerRepository),
        labelContainerUseCase = LabelContainerUseCase(containerRepository),
        arrangeShelvesUseCase = ArrangeShelvesUseCase(containerRepository),
        syncState = syncRepository.state,
        refreshComicBookCollectionUseCase = refreshComicBookCollection,
    )

    internal fun newPullListViewModel() = PullListViewModel(
        pullList,
        lookupWeeklyPullList,
        clock,
        lookupComicBookInCatalog,
        addToPullListUseCase = addToPullList,
        removeFromPullListUseCase = removeFromPullList,
        markPullListComicUseCase = MarkPullListComicUseCase(pullList),
        findOnMarketplaceUseCase = findOnMarketplace,
        marketplaceName = marketplaceLinks.name,
    )

    internal fun newPullListBuilderViewModel() = PullListBuilderViewModel(
        catalogSearchRepository,
        pullList,
        collectionRepository,
        addToPullListUseCase = addToPullList,
        removeFromPullListUseCase = removeFromPullList,
    )

    internal fun newUserStoryArcsViewModel() = UserStoryArcsViewModel(
        userStoryArcRepository,
        collectionRepository,
        toggleUserStoryArc,
        refreshComicBookCollection,
        deleteUserStoryArcUseCase = DeleteUserStoryArcUseCase(userStoryArcRepository),
        sortUserStoryArcsUseCase = SortUserStoryArcsUseCase(userStoryArcRepository),
    )

    internal fun newStoryArcBuilderViewModel() = StoryArcBuilderViewModel(
        catalogSearchRepository,
        lookupStoryArcInCatalog,
        saveUserStoryArc,
        userStoryArcRepository,
        collectionRepository,
    )

    internal fun newScanViewModel(
        mode: ScanMode = ScanMode.ADD,
        initialContainerId: ContainerId? = null,
    ) = ScanViewModel(
        queueComicBookScan,
        checkComicBookOwnership,
        nowMillis,
        mode,
        containerRepository,
        initialContainerId,
        checkContainerRoom,
        moveComicBookToContainerUseCase = moveComicBookToContainer,
    )

    /** Manual Lookup by title, for comics with no barcode (FEAT-55); they go in [targetContainerId]. */
    internal fun newManualCatalogLookupViewModel(targetContainerId: ContainerId? = null) = ManualCatalogLookupViewModel(
        catalogSearchRepository,
        collectionRepository,
        addComicBookToCollection,
        checkContainerRoom,
        targetContainerId,
    )

    internal fun newComicBookDetailViewModel(id: ComicBookId) = ComicBookDetailViewModel(
        id,
        lookupComicBookInCatalog,
        collectionRepository,
        pullList,
        lookupStoryArcInCatalog,
        UnlinkComicBookUseCase(collectionLinkRepository),
        saveComicBookAlias,
        addToPullListUseCase = addToPullList,
        removeFromPullListUseCase = removeFromPullList,
    )

    internal fun newLinkComicBookViewModel(entry: ComicBookCollectionEntry) =
        LinkComicBookViewModel(entry, catalogSearchRepository, LinkComicBookUseCase(collectionLinkRepository))

    internal fun newPriceCheckViewModel(entry: ComicBookCollectionEntry) = PriceCheckViewModel(priceCheckComicBook, entry, marketplaceLinks)

    internal fun newPreferredSellersViewModel() = PreferredSellersViewModel(preferredSellerRepository, SavePreferredSellersUseCase(preferredSellerRepository))

    internal fun newCreatorViewModel(id: ComicBookCreatorId) = CreatorViewModel(id, lookupComicBookCreatorInCatalog)

    internal fun newStoryArcViewModel(id: StoryArcId) = StoryArcViewModel(id, lookupStoryArcInCatalog)

    internal fun newComicBookReleaseWeekViewModel() = ComicBookReleaseWeekViewModel(streamWeeklyReleases, collectionRepository, clock)

    /**
     * The app on a device that can be pointed at any server (Android and desktop, FIX-103): an [AppGraph] for the server in
     * use, and a new one when that changes. The web app belongs to the server it came from, so it has just the one graph.
     */
    class OnDevice(
        private val engine: HttpClientEngine,
        private val tokens: TokenStore,
        private val localStore: KeyValueStore,
        private val appScope: CoroutineScope,
        private val clock: Clock,
        private val nowMillis: () -> Long,
        /** The server to use when none has been chosen yet, if the shell knows one. */
        presetServer: suspend () -> String? = { null },
    ) {
        sealed interface State {
            data object Opening : State

            /** A fresh install: there's nothing to show until the user says where their server is. */
            data object NoServer : State

            class Connected(
                val graph: AppGraph,
                val address: String,
            ) : State
        }

        private val servers = KeyValueStoreServerConnectionRepository(engine, localStore, tokens, stopUsingServer = ::stopWork)
        private val connectToServer = ConnectToServerUseCase(servers)
        private val mutableState = MutableStateFlow<State>(State.Opening)
        val state: StateFlow<State> = mutableState.asStateFlow()

        /** The app for the server in use, or null while there's none. */
        val graph: AppGraph? get() = (state.value as? State.Connected)?.graph

        /** What the graph in use runs its background work in. */
        private var work: Job? = null

        init {
            appScope.launch {
                servers.load(presetServer())
                servers.connection.collect { connection ->
                    // Finish with the last graph first: two at once would write the same files.
                    stopWork()
                    mutableState.value = connection?.let { State.Connected(graphFor(it.address.url), it.address.url) } ?: State.NoServer
                }
            }
        }

        private suspend fun stopWork() {
            work?.cancelAndJoin()
        }

        private fun graphFor(url: String): AppGraph {
            val scope = CoroutineScope(appScope.coroutineContext + SupervisorJob(appScope.coroutineContext[Job]))
            work = scope.coroutineContext[Job]
            return AppGraph(engine, url, SessionTransport.Bearer(tokens), localStore, scope, clock, nowMillis)
        }

        internal fun newServerConnectionViewModel(currentAddress: String = "") = ServerConnectionViewModel(connectToServer, currentAddress)
    }
}
