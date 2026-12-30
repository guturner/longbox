package com.guturner.longbox.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.guturner.longbox.domain.sorting.entities.StoryArcKey
import com.guturner.longbox.presentation.collecting.views.ComicBookCollectionViewModel
import com.guturner.longbox.presentation.collecting.views.ComicBookDetailViewModel
import com.guturner.longbox.presentation.collecting.views.LinkComicBookViewModel
import com.guturner.longbox.presentation.crediting.views.CreatorViewModel
import com.guturner.longbox.presentation.marketplace.views.PreferredSellersViewModel
import com.guturner.longbox.presentation.marketplace.views.PriceCheckViewModel
import com.guturner.longbox.presentation.pulling.views.ComicBookReleaseWeekViewModel
import com.guturner.longbox.presentation.pulling.views.PullListBuilderViewModel
import com.guturner.longbox.presentation.pulling.views.PullListViewModel
import com.guturner.longbox.presentation.scanning.constants.ScanMode
import com.guturner.longbox.presentation.scanning.views.ScanViewModel
import com.guturner.longbox.presentation.session.constants.SessionPhase
import com.guturner.longbox.presentation.session.views.SessionViewModel
import com.guturner.longbox.presentation.settings.views.DisplaySettingsViewModel
import com.guturner.longbox.presentation.sorting.states.ContainerState
import com.guturner.longbox.presentation.sorting.views.ContainerViewModel
import com.guturner.longbox.presentation.sorting.views.StoryArcViewModel
import com.guturner.longbox.presentation.tagging.views.StoryArcBuilderViewModel
import com.guturner.longbox.presentation.tagging.views.UserStoryArcsViewModel
import com.guturner.longbox.ui.collecting.ComicBookCollectionScreen
import com.guturner.longbox.ui.collecting.ComicBookDetailScreen
import com.guturner.longbox.ui.collecting.ComicDetailOrigin
import com.guturner.longbox.ui.collecting.LinkComicBookDialog
import com.guturner.longbox.ui.components.CenteredMessage
import com.guturner.longbox.ui.components.CoverSize
import com.guturner.longbox.ui.components.LocalCoverImageLoader
import com.guturner.longbox.ui.components.WindowFrame
import com.guturner.longbox.ui.crediting.CreatorScreen
import com.guturner.longbox.ui.logging.LogEntryScreen
import com.guturner.longbox.ui.logging.LogsScreen
import com.guturner.longbox.ui.marketplace.PriceCheckDialog
import com.guturner.longbox.ui.monitoring.ApiMonitorScreen
import com.guturner.longbox.ui.navigation.NavigationActions
import com.guturner.longbox.ui.navigation.NavigationMenuItem
import com.guturner.longbox.ui.pulling.PullListScanScreen
import com.guturner.longbox.ui.pulling.PullListScreen
import com.guturner.longbox.ui.pulling.ReleasesScreen
import com.guturner.longbox.ui.scanning.BarcodeFormatPicker
import com.guturner.longbox.ui.scanning.ManualLookupDialog
import com.guturner.longbox.ui.scanning.ScanScreen
import com.guturner.longbox.ui.session.ServerChoice
import com.guturner.longbox.ui.session.SignInScreen
import com.guturner.longbox.ui.settings.AppSettingsDialog
import com.guturner.longbox.ui.settings.DebugTools
import com.guturner.longbox.ui.sorting.ContainersScreen
import com.guturner.longbox.ui.sorting.ShelfZoom
import com.guturner.longbox.ui.sorting.StoryArcScreen
import com.guturner.longbox.ui.tagging.StoryArcsScreen
import com.guturner.longbox.ui.tasking.TasksScreen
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

/** The server's outside API usage against its limits (FEAT-40). */
@Serializable internal data object ApiMonitorRoute

/** The app's log (#155). */
@Serializable internal data object LogsRoute

@Serializable internal data class LogEntryRoute(val id: Long)

/** What's working in the background, to pause or stop (FEAT-52). */
@Serializable internal data object TasksRoute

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
    /** Where the browser came back to after a sign-in, when that's what opened the app (FIX-103). */
    signInReturnedTo: String? = null,
    onSignInReturnConsumed: () -> Unit = {},
    /** The server [graph] talks to, on devices that can change it. */
    server: ServerChoice? = null,
    /** Shown over whatever screen is open. */
    dialog: @Composable () -> Unit = {},
) {
    val display: DisplaySettingsViewModel = viewModel { graph.newDisplaySettingsViewModel() }
    val displaySettings by display.state.collectAsStateWithLifecycle()
    val themeMode = ThemeMode.entries.firstOrNull { it.name == displaySettings.themeMode } ?: ThemeMode.SYSTEM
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
                val session = viewModel { graph.newSessionViewModel() }
                LaunchedEffect(signInReturnedTo) {
                    if (signInReturnedTo != null) {
                        session.onSignInReturned(signInReturnedTo)
                        onSignInReturnConsumed()
                    }
                }
                when (session.phase.collectAsStateWithLifecycle().value) {
                    SessionPhase.RESTORING -> CenteredMessage("Opening your longbox…")

                    SessionPhase.SIGNED_OUT -> SignInScreen(session, server)

                    SessionPhase.SIGNED_IN -> SignedInApp(
                        graph,
                        platform,
                        themeMode,
                        onSignOut = session::signOut,
                        onThemeModeChange = { display.setThemeMode(it.name) },
                        pendingContainerId = pendingContainerId,
                        onContainerNavConsumed = onContainerNavConsumed,
                        server = server,
                    )
                }
                dialog()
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
    server: ServerChoice? = null,
) {
    val nav = rememberNavController()
    val navigator = remember(nav) { LongboxNavigator(nav) }
    // Activity/window-scoped so filters survive navigating into details and back.
    val comicBookCollectionViewModel: ComicBookCollectionViewModel = viewModel { graph.newComicBookCollectionViewModel() }
    val containersVm: ContainerViewModel = viewModel { graph.newContainerViewModel() }
    val containersState: ContainerState by containersVm.state.collectAsStateWithLifecycle()
    val pullListVm: PullListViewModel = viewModel { graph.newPullListViewModel() }
    // Activity/window-scoped: the library, comic detail and arcs screens share the arcs list (FEAT-33).
    val storyArcsVm: UserStoryArcsViewModel = viewModel { graph.newUserStoryArcsViewModel() }
    val manualScan: ScanViewModel = viewModel(key = "manual-scan") { graph.newScanViewModel() }
    var showManualLookup by remember { mutableStateOf(false) }

    /** Each opening of Manual Lookup starts its title search afresh, for the container it's opened in (FEAT-55). */
    var manualLookupOpenings by remember { mutableIntStateOf(0) }
    var activeContainer by remember { mutableStateOf<Container?>(null) }

    /** The copy Price Check is open for, and when it opened (FEAT-42). */
    var priceCheck by remember { mutableStateOf<Pair<ComicBookCollectionEntry, Long>?>(null) }
    var linkingByHand by remember { mutableStateOf<Pair<ComicBookCollectionEntry, Long>?>(null) }
    val libraryHistory = remember { LibraryHistory() }
    var showSettings by remember { mutableStateOf(false) }

    /** Counts openings of Settings, so each one starts from the server's current seller list. */
    var settingsOpenings by remember { mutableIntStateOf(0) }
    // The same instance as LongboxApp's: one per window.
    val display: DisplaySettingsViewModel = viewModel { graph.newDisplaySettingsViewModel() }
    val displaySettings by display.state.collectAsStateWithLifecycle()
    val coverSize = CoverSize.entries.firstOrNull { it.name == displaySettings.coverSize } ?: CoverSize.MEDIUM
    val shelfZoom = ShelfZoom.entries.firstOrNull { it.name == displaySettings.shelfZoom } ?: ShelfZoom.DEFAULT

    // Opens a new library screen showing [view]; back returns to the screen it was opened from (FIX-74).
    val openLibrary: (LibraryView) -> Unit = { view ->
        libraryHistory.prepare(view)
        navigator.openLibrary()
    }

    // The whole collection, filtered to [filter] (a creator's or a story arc's comics), not one container's.
    val showInLibrary: (ComicBookCollectionQueryFilter) -> Unit = { filter -> openLibrary(LibraryView(filter = filter)) }

    // The cog and the menu do the same on every page (FEAT-53). Picking the page already showing does nothing.
    val navigation = NavigationActions(
        onBack = navigator::back,
        onGoHome = navigator::goHome,
        onOpenSettings = {
            settingsOpenings++
            showSettings = true
        },
        onOpenMenuItem = { item ->
            when (item) {
                NavigationMenuItem.SHOW_ALL_COMICS -> {
                    val showsAll = navigator.isShowing(LibraryRoute) && activeContainer == null && comicBookCollectionViewModel.currentFilter.isEmpty
                    if (!showsAll) openLibrary(LibraryView())
                }

                NavigationMenuItem.NEW_RELEASES -> navigator.open(ReleasesRoute)

                NavigationMenuItem.PULL_LIST -> navigator.open(PullListRoute)

                NavigationMenuItem.STORY_ARCS -> navigator.open(StoryArcsRoute)

                NavigationMenuItem.TASKS -> navigator.open(TasksRoute)

                NavigationMenuItem.SIGN_OUT -> onSignOut()
            }
        },
    )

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
                navigation = navigation.copy(onBack = null),
                isBehindDialog = showSettings,
                shelfZoom = shelfZoom,
                onShelfZoomChange = { display.setShelfZoom(it.name) },
                onScanSearch = platform.scanner?.let { { nav.navigate(SearchScanRoute) } },
            )
        }
        composable<LibraryRoute> {
            ComicBookCollectionScreen(
                viewModel = comicBookCollectionViewModel,
                activeContainer = activeContainer,
                navigation = navigation,
                onOpenComic = { nav.navigate(ComicRoute(it.value)) },
                onScan = platform.scanner?.let { { nav.navigate(ScanRoute(check = false, containerId = activeContainer?.id?.value)) } },
                onAddManually = {
                    manualLookupOpenings++
                    showManualLookup = true
                },
                coverSize = coverSize,
                containers = containersState.containers,
                syncingContainerIds = containersState.syncingContainerIds,
                nowMillis = graph.nowMillis,
                storyArcs = storyArcsVm,
                onBrowseArcs = { nav.navigate(StoryArcsRoute) },
                onPriceCheck = { entry -> priceCheck = entry to graph.nowMillis() },
                onLinkByHand = { entry -> linkingByHand = entry to graph.nowMillis() },
                onOpenTasks = { navigator.open(TasksRoute) },
            )
            priceCheck?.let { (entry, openedAt) ->
                // Keyed by when it opened, so each Price Check starts fresh rather than showing an old answer.
                val vm = viewModel(key = "price-check-${entry.id.value}-$openedAt") { graph.newPriceCheckViewModel(entry) }
                PriceCheckDialog(vm, onDismiss = { priceCheck = null })
            }
            linkingByHand?.let { (entry, openedAt) ->
                // Keyed by when it opened, so each link starts fresh (FIX-93).
                val vm = viewModel(key = "link-${entry.id.value}-$openedAt") { graph.newLinkComicBookViewModel(entry) }
                LinkComicBookDialog(vm, onDismiss = { linkingByHand = null })
            }
        }
        composable<ComicRoute> { entry ->
            val route = entry.toRoute<ComicRoute>()
            val id = ComicBookId(route.id)
            val vm = viewModel(key = "comic-${id.value}") { graph.newComicBookDetailViewModel(id) }
            ComicBookDetailScreen(
                viewModel = vm,
                navigation = navigation,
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
            val vm = viewModel(key = "creator-${id.value}") { graph.newCreatorViewModel(id) }
            CreatorScreen(
                viewModel = vm,
                navigation = navigation,
                onShowAsWriter = { showInLibrary(ComicBookCollectionQueryFilter(writerIds = setOf(id))) },
                onShowAsArtist = { showInLibrary(ComicBookCollectionQueryFilter(artistIds = setOf(id))) },
            )
        }
        composable<StoryArcRoute> { entry ->
            val route = entry.toRoute<StoryArcRoute>()
            val id = StoryArcId.of(route.id, route.source)
            val vm = viewModel(key = "arc-${id.source}-${id.value}") { graph.newStoryArcViewModel(id) }
            StoryArcScreen(
                viewModel = vm,
                navigation = navigation,
                onShowInLibrary = { showInLibrary(ComicBookCollectionQueryFilter(storyArcs = setOf(StoryArcKey.Catalog(id)))) },
            )
        }
        composable<ReleasesRoute> {
            val vm = viewModel { graph.newComicBookReleaseWeekViewModel() }
            ReleasesScreen(
                vm,
                navigation = navigation,
                coverSize = coverSize,
                onOpenComic = { nav.navigate(ComicRoute(it.value, ComicDetailOrigin.NEW_RELEASES.name)) },
            )
        }
        composable<StoryArcsRoute> {
            val builderVm = viewModel { graph.newStoryArcBuilderViewModel() }
            StoryArcsScreen(
                viewModel = storyArcsVm,
                builderViewModel = builderVm,
                navigation = navigation,
                onOpenArc = { arc -> showInLibrary(ComicBookCollectionQueryFilter(storyArcs = setOf(StoryArcKey.of(arc)))) },
            )
        }
        composable<PullListRoute> {
            val builderVm = viewModel { graph.newPullListBuilderViewModel() }
            PullListScreen(
                viewModel = pullListVm,
                builderViewModel = builderVm,
                navigation = navigation,
                onScan = platform.scanner?.let { { nav.navigate(PullListScanRoute) } },
                onOpenComic = { nav.navigate(ComicRoute(it.value, ComicDetailOrigin.PULL_LIST.name)) },
                marketplaceName = pullListVm.marketplaceName,
                findOnMarketplace = pullListVm.findOnMarketplace,
            )
        }
        composable<PullListScanRoute> {
            val scanner = platform.scanner ?: return@composable
            PullListScanScreen(pullListVm, scanner, onClose = navigator::back)
        }
        composable<ApiMonitorRoute> {
            val vm = viewModel { graph.newApiMonitorViewModel() }
            ApiMonitorScreen(vm, navigation)
        }
        composable<LogsRoute> {
            val vm = viewModel { graph.newLogsViewModel() }
            LogsScreen(vm, navigation, graph.nowMillis, onOpenEntry = { nav.navigate(LogEntryRoute(it.id)) })
        }
        composable<LogEntryRoute> { entry ->
            val vm = viewModel { graph.newLogEntryViewModel(entry.toRoute<LogEntryRoute>().id) }
            LogEntryScreen(vm, navigation)
        }
        composable<TasksRoute> {
            val vm = viewModel { graph.newTasksViewModel() }
            TasksScreen(vm, navigation, graph.nowMillis)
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
                graph.newScanViewModel(if (route.check) ScanMode.CHECK else ScanMode.ADD, initialContainerId)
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

    if (showManualLookup) {
        val catalogLookup = viewModel(key = "manual-catalog-lookup-$manualLookupOpenings") { graph.newManualCatalogLookupViewModel(activeContainer?.id) }
        ManualLookupDialog(manualScan, catalogLookup, onDismiss = { showManualLookup = false })
    }

    if (showSettings) {
        val sellers = viewModel(key = "preferred-sellers-$settingsOpenings") { graph.newPreferredSellersViewModel() }
        AppSettingsDialog(
            coverSize = coverSize,
            themeMode = themeMode,
            onCoverSizeChange = { display.setCoverSize(it.name) },
            onThemeModeChange = onThemeModeChange,
            onDismiss = { showSettings = false },
            preferredSellers = sellers,
            debugTools = DebugTools(
                dump = viewModel(key = "debug-dump-$settingsOpenings") { graph.newDebugDumpViewModel() },
                onOpenApiMonitor = {
                    showSettings = false
                    navigator.open(ApiMonitorRoute)
                },
                onOpenLogs = {
                    showSettings = false
                    navigator.open(LogsRoute)
                },
            ),
            server = server?.copy(
                onChange = {
                    showSettings = false
                    server.onChange()
                },
            ),
        )
    }
}
