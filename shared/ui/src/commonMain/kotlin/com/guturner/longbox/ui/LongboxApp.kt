package com.guturner.longbox.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionQueryFilter
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.presentation.collecting.views.ComicBookCollectionViewModel
import com.guturner.longbox.presentation.collecting.views.ComicBookDetailViewModel
import com.guturner.longbox.presentation.crediting.views.CreatorViewModel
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
import com.guturner.longbox.ui.collecting.ComicBookCollectionScreen
import com.guturner.longbox.ui.collecting.ComicBookDetailScreen
import com.guturner.longbox.ui.components.CenteredMessage
import com.guturner.longbox.ui.components.WindowFrame
import com.guturner.longbox.ui.crediting.CreatorScreen
import com.guturner.longbox.ui.pulling.PullListScreen
import com.guturner.longbox.ui.pulling.ReleasesScreen
import com.guturner.longbox.ui.scanning.ManualEntryDialog
import com.guturner.longbox.ui.scanning.ScanScreen
import com.guturner.longbox.ui.session.SignInScreen
import com.guturner.longbox.ui.sorting.ContainersScreen
import com.guturner.longbox.ui.sorting.StoryArcScreen
import kotlinx.serialization.Serializable

@Serializable internal data object LibraryRoute

@Serializable internal data class ComicRoute(val id: Long)

@Serializable internal data class CreatorRoute(val id: Long)

@Serializable internal data class StoryArcRoute(val id: Long)

@Serializable internal data object ReleasesRoute

@Serializable internal data object PullListRoute

@Serializable internal data class ScanRoute(
    val check: Boolean,
    val containerId: String? = null,
)

@Serializable internal data object ContainersRoute

@Serializable internal data object HelpRoute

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
    CompositionLocalProvider(LocalPlatform provides platform) {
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
    // "Go home" means back to the library list (used by deep screens like Creator/StoryArc).
    val goHome: () -> Unit = { nav.popBackStack(LibraryRoute, inclusive = false) }
    // Activity/window-scoped so filters survive navigating into details and back.
    val comicBookCollectionViewModel: ComicBookCollectionViewModel = viewModel {
        ComicBookCollectionViewModel(
            graph.viewComicBookCollection,
            graph.refreshComicBookCollection,
            graph.removeComicBookFromCollection,
            graph.syncRepository,
            graph.containerRepository,
        )
    }
    val containersVm: ContainerViewModel = viewModel {
        ContainerViewModel(graph.containerRepository, graph.collectionRepository.observeComicBookCollectionEntries())
    }
    val containersState: ContainerState by containersVm.state.collectAsStateWithLifecycle()
    val pullListVm: PullListViewModel = viewModel { PullListViewModel(graph.pullList, graph.lookupWeeklyPullList, graph.clock) }
    val manualScan: ScanViewModel = viewModel(key = "manual-scan") {
        ScanViewModel(graph.queueComicBookScan, graph.checkComicBookOwnership, graph.nowMillis, containerRepository = graph.containerRepository)
    }
    var showManualEntry by remember { mutableStateOf(false) }
    var activeContainer by remember { mutableStateOf<Container?>(null) }
    val coverSize by graph.coverSize.collectAsStateWithLifecycle()

    NavHost(nav, startDestination = ContainersRoute) {
        composable<ContainersRoute> {
            ContainersScreen(
                viewModel = containersVm,
                onFilterByContainer = { container ->
                    activeContainer = container
                    comicBookCollectionViewModel.showOnly(ComicBookCollectionQueryFilter(containerIds = setOf(container.id)))
                    nav.navigate(LibraryRoute)
                },
                coverSize = coverSize,
                onCoverSizeChange = graph::setCoverSize,
                onBrowseAll = {
                    activeContainer = null
                    comicBookCollectionViewModel.clearFilters()
                    nav.navigate(LibraryRoute)
                },
                onOpenReleases = { nav.navigate(ReleasesRoute) },
                onOpenPullList = { nav.navigate(PullListRoute) },
                onOpenHelp = { nav.navigate(HelpRoute) },
                onSignOut = onSignOut,
                themeMode = themeMode,
                onThemeModeChange = onThemeModeChange,
            )
        }
        composable<LibraryRoute> {
            ComicBookCollectionScreen(
                viewModel = comicBookCollectionViewModel,
                activeContainer = activeContainer,
                onBack = { nav.popBackStack() },
                onOpenComic = { nav.navigate(ComicRoute(it.value)) },
                onScan = platform.scanner?.let { { nav.navigate(ScanRoute(check = false, containerId = activeContainer?.id?.value)) } },
                onAddManually = { showManualEntry = true },
                coverSize = coverSize,
                onCoverSizeChange = graph::setCoverSize,
                containers = containersState.containers,
                nowMillis = graph.nowMillis,
            )
        }
        composable<ComicRoute> { entry ->
            val id = ComicBookId(entry.toRoute<ComicRoute>().id)
            val vm = viewModel(key = "comic-${id.value}") { ComicBookDetailViewModel(id, graph.lookupComicBookInCatalog, graph.collectionRepository) }
            ComicBookDetailScreen(
                viewModel = vm,
                onGoHome = goHome,
                onOpenCreator = { nav.navigate(CreatorRoute(it.value)) },
                onOpenStoryArc = { nav.navigate(StoryArcRoute(it.id.value)) },
                onRemoveCopy = comicBookCollectionViewModel::remove,
                onAddSeriesToPullList = pullListVm::addSeries,
                containers = containersState.containers,
                onMoveToContainer = comicBookCollectionViewModel::moveToContainer,
                onRemoveFromContainer = comicBookCollectionViewModel::removeFromContainer,
                onCreateAndMove = { entryId, name, kind -> comicBookCollectionViewModel.createContainerAndMove(name, kind, entryId) },
            )
        }
        composable<CreatorRoute> { entry ->
            val id = ComicBookCreatorId(entry.toRoute<CreatorRoute>().id)
            val vm = viewModel(key = "creator-${id.value}") { CreatorViewModel(id, graph.lookupComicBookCreatorInCatalog) }
            CreatorScreen(
                viewModel = vm,
                onGoHome = goHome,
                onShowAsWriter = {
                    comicBookCollectionViewModel.showOnly(ComicBookCollectionQueryFilter(writerIds = setOf(id)))
                    goHome()
                },
                onShowAsArtist = {
                    comicBookCollectionViewModel.showOnly(ComicBookCollectionQueryFilter(artistIds = setOf(id)))
                    goHome()
                },
            )
        }
        composable<StoryArcRoute> { entry ->
            val id = StoryArcId(entry.toRoute<StoryArcRoute>().id)
            val vm = viewModel(key = "arc-${id.value}") { StoryArcViewModel(id, graph.lookupStoryArcInCatalog) }
            StoryArcScreen(
                viewModel = vm,
                onGoHome = goHome,
                onShowInLibrary = {
                    comicBookCollectionViewModel.showOnly(ComicBookCollectionQueryFilter(storyArcIds = setOf(id)))
                    goHome()
                },
            )
        }
        composable<ReleasesRoute> {
            val vm = viewModel { ComicBookReleaseWeekViewModel(graph.lookupWeeklyPullList, graph.collectionRepository, graph.clock) }
            ReleasesScreen(vm, onGoHome = goHome, coverSize = coverSize, onCoverSizeChange = graph::setCoverSize)
        }
        composable<PullListRoute> {
            val builderVm = viewModel { PullListBuilderViewModel(graph.catalogSearchRepository, graph.pullList, graph.collectionRepository) }
            PullListScreen(
                viewModel = pullListVm,
                builderViewModel = builderVm,
                onGoHome = goHome,
                coverSize = coverSize,
                onCoverSizeChange = graph::setCoverSize,
            )
        }
        composable<HelpRoute> {
            HelpScreen(onGoBack = { nav.popBackStack() })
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
                )
            }
            ScanScreen(vm, scanner, onClose = { nav.popBackStack() })
        }
    }

    // Deep-link navigation: longbox://containers/{uuid} → open that container's library view.
    LaunchedEffect(pendingContainerId, containersState.containers) {
        val id = pendingContainerId ?: return@LaunchedEffect
        val container = containersState.containers.firstOrNull { it.id.value.toString() == id }
        if (container != null) {
            onContainerNavConsumed()
            activeContainer = container
            comicBookCollectionViewModel.showOnly(ComicBookCollectionQueryFilter(containerIds = setOf(container.id)))
            nav.navigate(LibraryRoute) {
                popUpTo(ContainersRoute) { inclusive = false }
                launchSingleTop = true
            }
        }
    }

    if (showManualEntry) ManualEntryDialog(manualScan, onDismiss = { showManualEntry = false })
}

// ── Help / docs screen (FEAT-17) ─────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HelpScreen(onGoBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Help") },
                navigationIcon = {
                    IconButton(onClick = onGoBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            item {
                HelpSection(
                    "Getting started",
                    "Tap Scan to add comics by scanning barcodes. Comics go into your active container (stack or box).",
                )
            }
            item {
                HelpSection(
                    "Container types",
                    "Stack — comics on the shelf, no size limit.\nShort box — up to 100 comics.\nLong box — up to 250 comics.\n\n" +
                        "Tap a container on the home screen to browse its contents.",
                )
            }
            item {
                HelpSection(
                    "Pull list",
                    "Track new releases by publisher or series. Each Wednesday the list updates with that week's releases. Check off issues as you buy them.",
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
