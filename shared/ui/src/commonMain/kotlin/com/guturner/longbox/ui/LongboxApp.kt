package com.guturner.longbox.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import coil3.compose.LocalPlatformContext
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.scanning.constants.ComicBookBarcodeFormat
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionQueryFilter
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.entities.ShelfLayout
import com.guturner.longbox.domain.sorting.entities.StoryArcKey
import com.guturner.longbox.presentation.collecting.views.ComicBookCollectionViewModel
import com.guturner.longbox.presentation.collecting.views.ComicBookDetailViewModel
import com.guturner.longbox.presentation.collecting.views.LinkComicBookViewModel
import com.guturner.longbox.presentation.crediting.views.CreatorViewModel
import com.guturner.longbox.presentation.marketplace.views.PreferredSellersViewModel
import com.guturner.longbox.presentation.marketplace.views.PriceCheckViewModel
import com.guturner.longbox.presentation.monitoring.views.ApiMonitorViewModel
import com.guturner.longbox.presentation.pulling.views.ComicBookReleaseWeekViewModel
import com.guturner.longbox.presentation.pulling.views.PullListBuilderViewModel
import com.guturner.longbox.presentation.pulling.views.PullListViewModel
import com.guturner.longbox.presentation.scanning.constants.ScanMode
import com.guturner.longbox.presentation.scanning.views.ScanViewModel
import com.guturner.longbox.presentation.session.constants.SessionPhase
import com.guturner.longbox.presentation.session.views.SessionViewModel
import com.guturner.longbox.presentation.sorting.states.ContainerState
import com.guturner.longbox.presentation.sorting.views.ContainerViewModel
import com.guturner.longbox.presentation.sorting.views.StoryArcViewModel
import com.guturner.longbox.presentation.tagging.views.StoryArcBuilderViewModel
import com.guturner.longbox.presentation.tagging.views.UserStoryArcsViewModel
import com.guturner.longbox.ui.collecting.ComicBookCollectionScreen
import com.guturner.longbox.ui.collecting.ComicBookDetailScreen
import com.guturner.longbox.ui.collecting.ComicDetailOrigin
import com.guturner.longbox.ui.collecting.LinkComicBookDialog
import com.guturner.longbox.ui.components.BackAndHomeButtons
import com.guturner.longbox.ui.components.CenteredMessage
import com.guturner.longbox.ui.components.LocalCoverImageLoader
import com.guturner.longbox.ui.components.WindowFrame
import com.guturner.longbox.ui.crediting.CreatorScreen
import com.guturner.longbox.ui.marketplace.PriceCheckDialog
import com.guturner.longbox.ui.monitoring.ApiMonitorScreen
import com.guturner.longbox.ui.pulling.PullListScanScreen
import com.guturner.longbox.ui.pulling.PullListScreen
import com.guturner.longbox.ui.pulling.ReleasesScreen
import com.guturner.longbox.ui.scanning.BarcodeFormatPicker
import com.guturner.longbox.ui.scanning.ManualEntryDialog
import com.guturner.longbox.ui.scanning.ScanScreen
import com.guturner.longbox.ui.session.SignInScreen
import com.guturner.longbox.ui.sorting.ContainersScreen
import com.guturner.longbox.ui.sorting.StoryArcScreen
import com.guturner.longbox.ui.tagging.StoryArcsScreen
import kotlinx.serialization.Serializable

@Serializable internal data object LibraryRoute

/** A comic's detail page; [origin] is a [ComicDetailOrigin] name, deciding the actions it offers (FEAT-34). */
@Serializable internal data class ComicRoute(
    val id: Long,
    val origin: String = ComicDetailOrigin.LIBRARY.name,
)

@Serializable internal data class CreatorRoute(val id: Long)

@Serializable internal data class StoryArcRoute(
    val id: Long,
    /** The catalog the arc is from (FEAT-45); null for Metron. */
    val source: String? = null,
)

@Serializable internal data object ReleasesRoute

@Serializable internal data object PullListRoute

/** The camera, to check off the pull list at the shop (FIX-87). */
@Serializable internal data object PullListScanRoute

@Serializable internal data object StoryArcsRoute

@Serializable internal data class ScanRoute(
    val check: Boolean,
    val containerId: String? = null,
)

@Serializable internal data object ContainersRoute

@Serializable internal data object HelpRoute

/** The server's outside API usage against its limits (FEAT-40). */
@Serializable internal data object ApiMonitorRoute

/** The camera, to search the shelves by barcode (FEAT-35). */
@Serializable internal data object SearchScanRoute

/** Root of every client. Platform shells only supply [graph] and [platform].
 * [pendingContainerId] is the UUID string from a deep link (longbox://containers/{uuid}), if any.
 * [onContainerNavConsumed] is called once navigation has been triggered, so the host can clear it.
 */
@Composable
fun LongboxApp(
    graph: AppGraph,
    platform: PlatformServices,
    pendingContainerId: String? = null,
    onContainerNavConsumed: () -> Unit = {},
) {
    val themeMode by graph.themeMode.collectAsStateWithLifecycle()
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalPlatformContext.current
    val coverImageLoader = remember(graph, context) { graph.newImageLoader(context) }
    CompositionLocalProvider(LocalPlatform provides platform, LocalCoverImageLoader provides coverImageLoader) {
        LongboxTheme(isDark = isDark) {
            WindowFrame(platform.windowControls) {
                val session = viewModel { SessionViewModel(graph.sessionRepository) }
                when (session.phase.collectAsStateWithLifecycle().value) {
                    SessionPhase.RESTORING -> CenteredMessage("Opening your longbox…")

                    SessionPhase.SIGNED_OUT -> SignInScreen(session)

                    SessionPhase.SIGNED_IN -> SignedInApp(
                        graph,
                        platform,
                        themeMode,
                        onSignOut = session::signOut,
                        onThemeModeChange = graph::setThemeMode,
                        pendingContainerId = pendingContainerId,
                        onContainerNavConsumed = onContainerNavConsumed,
                    )
                }
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun SignedInApp(
    graph: AppGraph,
    platform: PlatformServices,
    themeMode: ThemeMode,
    onSignOut: () -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    pendingContainerId: String? = null,
    onContainerNavConsumed: () -> Unit = {},
) {
    val nav = rememberNavController()
    val navigator = remember(nav) { LongboxNavigator(nav) }
    // Activity/window-scoped so filters survive navigating into details and back.
    val comicBookCollectionViewModel: ComicBookCollectionViewModel = viewModel {
        ComicBookCollectionViewModel(
            graph.viewComicBookCollection,
            graph.refreshComicBookCollection,
            graph.removeComicBookFromCollection,
            graph.syncRepository,
            graph.containerRepository,
            graph.checkContainerRoom,
            graph.arcAliases,
            graph.saveComicBookDivider,
        )
    }
    val containersVm: ContainerViewModel = viewModel {
        ContainerViewModel(graph.containerRepository, graph.collectionRepository.observeComicBookCollectionEntries(), graph.arcAliases)
    }
    val containersState: ContainerState by containersVm.state.collectAsStateWithLifecycle()
    val pullListVm: PullListViewModel = viewModel {
        PullListViewModel(graph.pullList, graph.lookupWeeklyPullList, graph.clock, graph.lookupComicBookInCatalog)
    }
    // Activity/window-scoped: the library, comic detail and arcs screens share the arcs list (FEAT-33).
    val storyArcsVm: UserStoryArcsViewModel = viewModel {
        UserStoryArcsViewModel(
            graph.userStoryArcRepository,
            graph.collectionRepository,
            graph.toggleUserStoryArc,
            graph.refreshComicBookCollection,
        )
    }
    val manualScan: ScanViewModel = viewModel(key = "manual-scan") {
        ScanViewModel(
            graph.queueComicBookScan,
            graph.checkComicBookOwnership,
            graph.nowMillis,
            containerRepository = graph.containerRepository,
            checkContainerRoomUseCase = graph.checkContainerRoom,
        )
    }
    var showManualEntry by remember { mutableStateOf(false) }
    var activeContainer by remember { mutableStateOf<Container?>(null) }

    /** The copy Price Check is open for, and when it opened (FEAT-42). */
    var priceCheck by remember { mutableStateOf<Pair<ComicBookCollectionEntry, Long>?>(null) }
    var linkingByHand by remember { mutableStateOf<Pair<ComicBookCollectionEntry, Long>?>(null) }
    val libraryHistory = remember { LibraryHistory() }
    val coverSize by graph.coverSize.collectAsStateWithLifecycle()
    val shelfZoom by graph.shelfZoom.collectAsStateWithLifecycle()

    // Opens a new library screen showing [view]; back returns to the screen it was opened from (FIX-74).
    val openLibrary: (LibraryView) -> Unit = { view ->
        libraryHistory.prepare(view)
        navigator.openLibrary()
    }

    // The whole collection, filtered to [filter] (a creator's or a story arc's comics), not one container's.
    val showInLibrary: (ComicBookCollectionQueryFilter) -> Unit = { filter -> openLibrary(LibraryView(filter = filter)) }

    // The library view model is shared, so each library screen's view is saved when it's left and put back when
    // it shows again (FIX-74). This runs as navigation happens, before either screen draws, so nothing flickers.
    DisposableEffect(nav) {
        var libraryShowing: String? = null
        val libraryEntries = mutableMapOf<String, NavBackStackEntry>()
        val listener = NavController.OnDestinationChangedListener { controller, _, _ ->
            libraryShowing?.let {
                libraryHistory.leave(it, comicBookCollectionViewModel.currentFilter)
                // A selection belongs to the screen it was made on, so leaving drops it (FIX-91).
                comicBookCollectionViewModel.clearSelection()
            }
            val entry = controller.currentBackStackEntry
            libraryShowing = entry?.takeIf { it.destination.hasRoute<LibraryRoute>() }?.id
            libraryShowing?.let { key ->
                val view = libraryHistory.enter(key)
                activeContainer = view.container
                comicBookCollectionViewModel.showOnly(view.filter)
            }
            // Forget library screens that have been popped off for good.
            entry?.takeIf { libraryShowing != null }?.let { libraryEntries[it.id] = it }
            libraryEntries.values.removeAll { it.lifecycle.currentState == Lifecycle.State.DESTROYED }
            libraryHistory.retainOnly(libraryEntries.keys)
        }
        nav.addOnDestinationChangedListener(listener)
        onDispose { nav.removeOnDestinationChangedListener(listener) }
    }

    NavHost(nav, startDestination = ContainersRoute) {
        composable<ContainersRoute> {
            ContainersScreen(
                viewModel = containersVm,
                onFilterByContainer = { container ->
                    openLibrary(LibraryView(container, ComicBookCollectionQueryFilter(containerIds = setOf(container.id))))
                },
                coverSize = coverSize,
                onCoverSizeChange = graph::setCoverSize,
                shelfZoom = shelfZoom,
                onShelfZoomChange = graph::setShelfZoom,
                onBrowseAll = { openLibrary(LibraryView()) },
                onOpenReleases = { nav.navigate(ReleasesRoute) },
                onOpenPullList = { nav.navigate(PullListRoute) },
                onOpenHelp = { nav.navigate(HelpRoute) },
                onOpenApiMonitor = { nav.navigate(ApiMonitorRoute) },
                onSignOut = onSignOut,
                themeMode = themeMode,
                onThemeModeChange = onThemeModeChange,
                onScanSearch = platform.scanner?.let { { nav.navigate(SearchScanRoute) } },
                newPreferredSellersViewModel = { PreferredSellersViewModel(graph.preferredSellerRepository) },
            )
        }
        composable<LibraryRoute> {
            ComicBookCollectionScreen(
                viewModel = comicBookCollectionViewModel,
                activeContainer = activeContainer,
                onBack = navigator::back,
                onGoHome = navigator::goHome,
                onOpenComic = { nav.navigate(ComicRoute(it.value)) },
                onScan = platform.scanner?.let { { nav.navigate(ScanRoute(check = false, containerId = activeContainer?.id?.value)) } },
                onAddManually = { showManualEntry = true },
                coverSize = coverSize,
                onCoverSizeChange = graph::setCoverSize,
                containers = containersState.containers,
                nowMillis = graph.nowMillis,
                storyArcs = storyArcsVm,
                onBrowseArcs = { nav.navigate(StoryArcsRoute) },
                onPriceCheck = { entry -> priceCheck = entry to graph.nowMillis() },
                onLinkByHand = { entry -> linkingByHand = entry to graph.nowMillis() },
            )
            priceCheck?.let { (entry, openedAt) ->
                // Keyed by when it opened, so each Price Check starts fresh rather than showing an old answer.
                val vm = viewModel(key = "price-check-${entry.id.value}-$openedAt") { PriceCheckViewModel(graph.priceCheckComicBook, entry) }
                PriceCheckDialog(vm, graph.marketplaceLinks, onDismiss = { priceCheck = null })
            }
            linkingByHand?.let { (entry, openedAt) ->
                // Keyed by when it opened, so each link starts fresh (FIX-93).
                val vm = viewModel(key = "link-${entry.id.value}-$openedAt") {
                    LinkComicBookViewModel(entry, graph.catalogSearchRepository, graph.collectionLinkRepository)
                }
                LinkComicBookDialog(vm, onDismiss = { linkingByHand = null })
            }
        }
        composable<ComicRoute> { entry ->
            val route = entry.toRoute<ComicRoute>()
            val id = ComicBookId(route.id)
            val vm = viewModel(key = "comic-${id.value}") {
                ComicBookDetailViewModel(
                    id,
                    graph.lookupComicBookInCatalog,
                    graph.collectionRepository,
                    graph.pullList,
                    graph.lookupStoryArcInCatalog,
                    graph.collectionLinkRepository,
                    graph.saveComicBookAlias,
                )
            }
            ComicBookDetailScreen(
                viewModel = vm,
                onBack = navigator::back,
                onGoHome = navigator::goHome,
                onOpenCreator = { nav.navigate(CreatorRoute(it.value)) },
                onOpenStoryArc = { nav.navigate(StoryArcRoute(it.id.value, it.id.sourceName)) },
                onRemoveCopy = comicBookCollectionViewModel::remove,
                containers = containersState.containers,
                onMoveToContainer = comicBookCollectionViewModel::moveToContainer,
                onRemoveFromContainer = comicBookCollectionViewModel::removeFromContainer,
                onCreateAndMove = { entryId, name, kind -> comicBookCollectionViewModel.createContainerAndMove(name, kind, entryId) },
                storyArcs = storyArcsVm,
                onBrowseArcs = { nav.navigate(StoryArcsRoute) },
                onShowArc = { key -> showInLibrary(ComicBookCollectionQueryFilter(storyArcs = setOf(key))) },
                onShowCharacter = { id -> showInLibrary(ComicBookCollectionQueryFilter(characters = setOf(id))) },
                origin = ComicDetailOrigin.entries.firstOrNull { it.name == route.origin } ?: ComicDetailOrigin.LIBRARY,
            )
        }
        composable<CreatorRoute> { entry ->
            val id = ComicBookCreatorId(entry.toRoute<CreatorRoute>().id)
            val vm = viewModel(key = "creator-${id.value}") { CreatorViewModel(id, graph.lookupComicBookCreatorInCatalog) }
            CreatorScreen(
                viewModel = vm,
                onBack = navigator::back,
                onGoHome = navigator::goHome,
                onShowAsWriter = { showInLibrary(ComicBookCollectionQueryFilter(writerIds = setOf(id))) },
                onShowAsArtist = { showInLibrary(ComicBookCollectionQueryFilter(artistIds = setOf(id))) },
            )
        }
        composable<StoryArcRoute> { entry ->
            val route = entry.toRoute<StoryArcRoute>()
            val id = StoryArcId.of(route.id, route.source)
            val vm = viewModel(key = "arc-${id.source}-${id.value}") { StoryArcViewModel(id, graph.lookupStoryArcInCatalog) }
            StoryArcScreen(
                viewModel = vm,
                onBack = navigator::back,
                onGoHome = navigator::goHome,
                onShowInLibrary = { showInLibrary(ComicBookCollectionQueryFilter(storyArcs = setOf(StoryArcKey.Catalog(id)))) },
            )
        }
        composable<ReleasesRoute> {
            val vm = viewModel { ComicBookReleaseWeekViewModel(graph.streamWeeklyReleases, graph.collectionRepository, graph.clock) }
            ReleasesScreen(
                vm,
                onBack = navigator::back,
                onGoHome = navigator::goHome,
                coverSize = coverSize,
                onCoverSizeChange = graph::setCoverSize,
                onOpenComic = { nav.navigate(ComicRoute(it.value, ComicDetailOrigin.NEW_RELEASES.name)) },
            )
        }
        composable<StoryArcsRoute> {
            val builderVm = viewModel {
                StoryArcBuilderViewModel(
                    graph.catalogSearchRepository,
                    graph.lookupStoryArcInCatalog,
                    graph.saveUserStoryArc,
                    graph.userStoryArcRepository,
                    graph.collectionRepository,
                )
            }
            StoryArcsScreen(
                viewModel = storyArcsVm,
                builderViewModel = builderVm,
                onBack = navigator::back,
                onGoHome = navigator::goHome,
                onOpenArc = { arc -> showInLibrary(ComicBookCollectionQueryFilter(storyArcs = setOf(StoryArcKey.of(arc)))) },
            )
        }
        composable<PullListRoute> {
            val builderVm = viewModel { PullListBuilderViewModel(graph.catalogSearchRepository, graph.pullList, graph.collectionRepository) }
            PullListScreen(
                viewModel = pullListVm,
                builderViewModel = builderVm,
                onBack = navigator::back,
                onGoHome = navigator::goHome,
                onScan = platform.scanner?.let { { nav.navigate(PullListScanRoute) } },
                onOpenComic = { nav.navigate(ComicRoute(it.value, ComicDetailOrigin.PULL_LIST.name)) },
                marketplaceName = graph.marketplaceLinks.name,
                findOnMarketplace = { comic -> graph.findOnMarketplace(comic) },
            )
        }
        composable<PullListScanRoute> {
            val scanner = platform.scanner ?: return@composable
            PullListScanScreen(pullListVm, scanner, onClose = navigator::back)
        }
        composable<ApiMonitorRoute> {
            val vm = viewModel { ApiMonitorViewModel(graph.apiUsageRepository) }
            ApiMonitorScreen(vm, onBack = navigator::back, onGoHome = navigator::goHome)
        }
        composable<HelpRoute> {
            HelpScreen(onBack = navigator::back, onGoHome = navigator::goHome)
        }
        composable<SearchScanRoute> {
            val scanner = platform.scanner ?: return@composable
            // The first barcode read fills the shelves' search with "barcode = …" and goes back to them.
            var format by remember { mutableStateOf(ComicBookBarcodeFormat.DEFAULT) }
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    scanner.Content(
                        format = format,
                        onDetected = { mainCode, addOn ->
                            containersVm.searchForBarcode(mainCode, addOn)
                            navigator.back()
                            true
                        },
                        onClose = navigator::back,
                    )
                }
                BarcodeFormatPicker(format, onFormat = { format = it }, modifier = Modifier.fillMaxWidth().padding(12.dp))
            }
        }
        composable<ScanRoute> { entry ->
            val scanner = platform.scanner ?: return@composable
            val route = entry.toRoute<ScanRoute>()
            val initialContainerId = route.containerId?.let { ContainerId(it) }
            val vm = viewModel(key = "scan-${route.check}-${route.containerId}") {
                ScanViewModel(
                    graph.queueComicBookScan,
                    graph.checkComicBookOwnership,
                    graph.nowMillis,
                    if (route.check) ScanMode.CHECK else ScanMode.ADD,
                    graph.containerRepository,
                    initialContainerId,
                    graph.checkContainerRoom,
                )
            }
            ScanScreen(vm, scanner, onClose = navigator::back)
        }
    }

    // Deep-link navigation: longbox://containers/{uuid} → open that container's library view.
    LaunchedEffect(pendingContainerId, containersState.containers) {
        val id = pendingContainerId ?: return@LaunchedEffect
        val container = containersState.containers.firstOrNull { it.id.value.toString() == id }
        if (container != null) {
            onContainerNavConsumed()
            libraryHistory.prepare(LibraryView(container, ComicBookCollectionQueryFilter(containerIds = setOf(container.id))))
            nav.navigate(LibraryRoute) {
                popUpTo(ContainersRoute) { inclusive = false }
            }
        }
    }

    if (showManualEntry) ManualEntryDialog(manualScan, onDismiss = { showManualEntry = false })
}

// ── Help / docs screen (FEAT-17) ─────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HelpScreen(
    onBack: () -> Unit,
    onGoHome: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Help") },
                navigationIcon = { BackAndHomeButtons(onBack, onGoHome) },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            item {
                HelpSection(
                    "Getting started",
                    "Open a container and tap the barcode button to add comics by scanning them. They go into that container. " +
                        "No camera? Menu → Manual UPC Lookup, inside a container.",
                )
            }
            item {
                HelpSection(
                    "Container types",
                    "Stack — comics on the shelf, no size limit.\nShort box — up to 150 comics.\nLong box — up to 300 comics.\n\n" +
                        "Tap a container on the home screen to browse its contents.",
                )
            }
            item {
                HelpSection(
                    "Story arcs",
                    "On Show All Comics, Menu → Story Arcs lists your arcs, the same on every device. Tap + to add a story arc or event " +
                        "from the catalog, or make your own with a name, description, image and colour. Tap an arc to see its comics. " +
                        "The sort button orders the list by name or alias, A to Z or Z to A, the same on every device.\n\n" +
                        "To add comics to an arc by hand, open Story Arcs on a comic's page and tap the pencil, or long-press comics to select " +
                        "them and tap Tag. + New arc there opens Story Arcs to add, change or delete arcs; come back and the list is " +
                        "still open with your changes. Arcs show on the covers by colour and name; up to 3, then \"+N more\".",
                )
            }
            item {
                HelpSection(
                    "API Monitor",
                    "Menu → API Monitor, on the home screen, shows how much of Metron's, ComicVine's and eBay's limits the server has " +
                        "used. Pick a range, a provider, one of its limits and a resource; tap or point at a bar for its numbers. The " +
                        "dashed lines are where Longbox warns and where it holds requests back so a limit is never hit. They're set in " +
                        "the server's integrations.yml and can't be changed in the app. Metron's and eBay's numbers come from them where " +
                        "they say; ComicVine's are Longbox's own count.",
                )
            }
            item {
                HelpSection(
                    "Aliases",
                    "Give an issue your own title and issue number: on its page, tap the pencil beside the title. \"Batman: Rebirth\" #1 can " +
                        "file as Batman #0.5, say. It goes with every copy of the issue, the same on every device, and the catalog's stay as they are. " +
                        "Sort by Title Alias or Issue Number Alias to file comics by them (an issue without one sorts by its own), and search " +
                        "finds them under series and issue. Story arcs take an alias the same way, sorted by Event / Arc Alias.",
                )
            }
            item {
                HelpSection(
                    "Shelves",
                    "Each shelf holds up to ${ShelfLayout.SLOTS_PER_SHELF} containers. Pinch, or hold Ctrl (⌘ on a Mac) and turn the mouse " +
                        "wheel, to zoom: zoom all the way out to see a whole shelf across, zoom in to see how full each box is.\n\n" +
                        "Zoomed in, a shelf can hold more than fits across: swipe sideways, or on a computer press the " +
                        "← and → arrow keys, to see the rest, one container at a time.\n\n" +
                        "Long-press a container and drag it to move it. Zoom out to reach a shelf's last slots.",
                )
            }
            item {
                HelpSection(
                    "Search",
                    "The search bar above the shelves searches your whole collection. Type words to match anywhere, or clauses joined by AND: " +
                        "publisher IS DC Comics AND issue BETWEEN 30 AND 50, writer CONTAINS king, year >= 2020, arc IS Absolute Power, " +
                        "character IS Batman. Fields: publisher, series, issue, writer, artist, creator, arc, character, year, container, barcode. " +
                        "Suggestions complete what you're typing. Containers with matches stay in colour with a count; the rest fade.\n\n" +
                        "The barcode button beside the search bar scans a comic and searches for it.",
                )
            }
            item {
                HelpSection(
                    "Pull list",
                    "Track new releases by publisher or series. Each Wednesday the list updates with that week's releases. Check off issues as you buy them. " +
                        "Tap a comic here or in New Releases to see its details.",
                )
            }
            item {
                HelpSection(
                    "Barcode scanning",
                    "Comics use EAN-13 (12-digit) + EAN-5 (5-digit add-on) barcodes. Keep the full barcode in frame to capture all 17 digits — " +
                        "the add-on identifies the specific cover and issue number.",
                )
            }
            item {
                HelpSection(
                    "Processing comic",
                    "Tiles labelled \"Processing comic\" are waiting for a catalog lookup (Metron). Tap the tile for details and to re-scan or remove it.",
                )
            }
            item {
                HelpSection(
                    "Box view",
                    "When browsing a container, tap the box icon in the top-right to switch between grid and box-browse view. " +
                        "In box view, long-press the peek strip at the bottom to activate fast-scroll (3× drag speed).",
                )
            }
        }
    }
}

@Composable
private fun HelpSection(
    title: String,
    body: String,
) {
    Column(Modifier.padding(vertical = 10.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
