package com.guturner.longbox.ui.collecting

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.session.entities.SyncState
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSortField
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortLevel
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.ComicBookDivider
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.entities.Facet
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.presentation.collecting.views.ComicBookCollectionViewModel
import com.guturner.longbox.presentation.tagging.views.UserStoryArcsViewModel
import com.guturner.longbox.ui.LongboxRainbow
import com.guturner.longbox.ui.components.BigActionButton
import com.guturner.longbox.ui.components.CenteredMessage
import com.guturner.longbox.ui.components.CoverImage
import com.guturner.longbox.ui.components.CoverSize
import com.guturner.longbox.ui.components.LinkedByHandBadge
import com.guturner.longbox.ui.components.ManualLookupIcon
import com.guturner.longbox.ui.components.MetronAttribution
import com.guturner.longbox.ui.components.PendingCover
import com.guturner.longbox.ui.components.PendingScanStatus
import com.guturner.longbox.ui.components.ScanButton
import com.guturner.longbox.ui.components.SearchTextField
import com.guturner.longbox.ui.components.relativeTime
import com.guturner.longbox.ui.navigation.LongboxNavigationBar
import com.guturner.longbox.ui.navigation.NavigationActions
import com.guturner.longbox.ui.navigation.PageMenuItem
import com.guturner.longbox.ui.navigation.RefreshButton
import com.guturner.longbox.ui.sorting.ComicBookDividerDialog
import com.guturner.longbox.ui.sorting.MoveToContainerSheet
import com.guturner.longbox.ui.sorting.ShelfSearchBar
import com.guturner.longbox.ui.sorting.fillLabelColorOnSurface
import com.guturner.longbox.ui.tagging.StoryArcBadges
import com.guturner.longbox.ui.tagging.UserStoryArcSheet
import com.guturner.longbox.ui.tagging.rememberArcSheetVisibility
import longbox.shared.ui.generated.resources.Res
import longbox.shared.ui.generated.resources.ic_comic_book_divider
import org.jetbrains.compose.resources.painterResource

/**
 * A container's big floating buttons on the right, top to bottom: a new divider in front of the page showing, in the
 * rainbow's Digital Blue (FEAT-47), Manual UPC Lookup in its Tangerine (FEAT-53), and Scan (FIX-96), so the thumb
 * rests on Scan. A null callback leaves its button out. Where the window is too short to stack them, as on a phone
 * held sideways, they stand in a row.
 */
@Composable
internal fun ComicBookCollectionFabs(
    onAddDivider: (() -> Unit)?,
    onAddManually: (() -> Unit)?,
    onScan: (() -> Unit)?,
) {
    val buttons: @Composable () -> Unit = {
        if (onAddDivider != null) {
            BigActionButton(
                icon = painterResource(Res.drawable.ic_comic_book_divider),
                description = "Add divider",
                onClick = onAddDivider,
                containerColor = LongboxRainbow[DIGITAL_BLUE],
                contentColor = Color.White,
            )
        }
        if (onAddManually != null) {
            BigActionButton(
                icon = rememberVectorPainter(ManualLookupIcon),
                description = "Manual UPC Lookup",
                onClick = onAddManually,
                containerColor = LongboxRainbow[TANGERINE],
                contentColor = Color.Black,
            )
        }
        if (onScan != null) ScanButton(onScan)
    }
    BoxWithConstraints {
        if (maxHeight < STACKED_BUTTONS_MIN_HEIGHT) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { buttons() }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.End) { buttons() }
        }
    }
}

/**
 * What the library says with no comics to show: in the container called [containerName], or across the whole library
 * when null. Comics still on their way are never called missing (FIX-102).
 */
internal fun nothingToShowMessage(
    containerName: String?,
    isContainerSyncing: Boolean,
    totalInCollection: Int,
    sync: SyncState,
): String = when {
    containerName != null && isContainerSyncing && sync.isServerReachable ->
        "Syncing the comics in $containerName…\nThey'll show here as soon as they arrive."

    containerName != null && isContainerSyncing ->
        "The comics in $containerName haven't synced to this device yet.\nThey'll show here once the server can be reached."

    containerName != null -> "No comics in $containerName yet.\nScan a barcode to add your first comic."

    totalInCollection == 0 && sync.isServerReachable && sync.lastSyncedAtEpochMillis == null ->
        "Syncing your comics…\nThey'll show here as soon as they arrive."

    totalInCollection == 0 -> "Your longbox is empty.\nScan a barcode to add your first comic."

    else -> "No comics match these filters."
}

private enum class FacetKind(val label: String) {
    SERIES("Title"),
    WRITER("Writer"),
    ARTIST("Artist"),
    EVENT("Event"),
    CHARACTER("Character"),
    PUBLISHER("Publisher"),
}

@Composable
internal fun ComicBookCollectionScreen(
    viewModel: ComicBookCollectionViewModel,
    activeContainer: Container?,
    navigation: NavigationActions,
    onOpenComic: (ComicBookId) -> Unit,
    onScan: (() -> Unit)?,
    onAddManually: () -> Unit,
    coverSize: CoverSize,
    containers: List<Container> = emptyList(),
    /** Containers whose comics are still syncing, so one doesn't look empty meanwhile (FIX-102). */
    syncingContainerIds: Set<ContainerId> = emptySet(),
    nowMillis: () -> Long = { 0L },
    /** The user's arcs list, for badges and attaching arcs to a selection (FEAT-33); null hides both. */
    storyArcs: UserStoryArcsViewModel? = null,
    onBrowseArcs: () -> Unit = {},
    /** Opens Price Check for one identified comic (FEAT-42); null leaves it out of the selection actions. */
    onPriceCheck: ((ComicBookCollectionEntry) -> Unit)? = null,
    /** Links a scan Metron couldn't match to its comic by hand (FIX-93); null leaves it out. */
    onLinkByHand: ((ComicBookCollectionEntry) -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val arcsState = storyArcs?.state?.collectAsStateWithLifecycle()?.value
    // Still open after a trip to the arcs page, with what changed there (FIX-97).
    val arcSheet = rememberArcSheetVisibility(onReturnFromArcsPage = { storyArcs?.refresh() })
    val snackbar = remember { SnackbarHostState() }
    var openFacet by remember { mutableStateOf<FacetKind?>(null) }
    var filterOpen by remember { mutableStateOf(false) }
    var moveSheetEntry by remember { mutableStateOf<ComicBookCollectionEntryId?>(null) }
    var showMultiMoveSheet by remember { mutableStateOf(false) }
    // The selection action last picked, kept here for the next batch: a finished action lets go of its comics (FIX-94).
    val pickedSelectionAction = remember { mutableStateOf(SelectionAction.MOVE) }
    var diagnosticEntry by remember { mutableStateOf<ComicBookCollectionEntry?>(null) }
    var showSortDialog by remember { mutableStateOf(false) }
    val selectedCounts = mapOf(
        FacetKind.SERIES to state.query.filter.seriesIds.size,
        FacetKind.WRITER to state.query.filter.writerIds.size,
        FacetKind.ARTIST to state.query.filter.artistIds.size,
        FacetKind.EVENT to state.query.filter.storyArcs.size,
        FacetKind.CHARACTER to state.query.filter.characters.size,
        FacetKind.PUBLISHER to state.query.filter.publisherIds.size,
    )
    // The filter menu's own filters; the search bar has its own clear button.
    val hasActiveFilters = !state.query.filter.copy(text = "").isEmpty
    // Box view is the default when browsing a specific container; grid otherwise.
    var boxView by remember(activeContainer) { mutableStateOf(activeContainer != null) }
    val showsBox = boxView && activeContainer != null
    // Where the page showing in the box view stands in the box, so a new divider goes in front of it (FEAT-47).
    var boxPosition by remember(activeContainer) { mutableStateOf(0) }
    // The divider dialog: adding one at a position, or changing one already in the box.
    var dividerDialog by remember { mutableStateOf<DividerDialog?>(null) }
    val dividerBox = state.box.takeIf { showsBox }
    var isCarryingDivider by remember(activeContainer, boxView) { mutableStateOf(false) }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it.text)
            viewModel.dismissMessage()
        }
    }

    Scaffold(
        topBar = {
            Column {
                LongboxNavigationBar(
                    title = activeContainer?.name ?: collectionTitle(state.totalInCollection),
                    navigation = navigation,
                    // On a phone, a box's name, or a count from 1,000 comics (FIX-95), runs out of room at full size.
                    shrinksTitle = activeContainer != null || shrinksCollectionTitle(state.totalInCollection),
                    pageMenuItems = if (state.comicBookCollectionEntries.any { it.comicBook == null }) {
                        listOf(PageMenuItem("Remove all unresolved", viewModel::removeAllUnresolved))
                    } else {
                        emptyList()
                    },
                    actions = {
                        if (activeContainer != null) {
                            IconButton(onClick = { boxView = !boxView }) {
                                Icon(
                                    if (boxView) Icons.Filled.GridView else Icons.Filled.PhotoLibrary,
                                    contentDescription = if (boxView) "Switch to grid" else "Switch to box view",
                                )
                            }
                        }
                        RefreshButton(viewModel::refresh)
                        // Sort button; in a container, the order is saved for every device
                        IconButton(onClick = { showSortDialog = true }) {
                            Icon(Icons.Filled.Sort, contentDescription = "Sort")
                        }
                        // Filter button with dropdown
                        Box {
                            IconButton(onClick = { filterOpen = true }) {
                                Icon(Icons.Filled.FilterList, contentDescription = "Filter")
                            }
                            if (hasActiveFilters) {
                                Badge(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 6.dp)) {}
                            }
                            DropdownMenu(expanded = filterOpen, onDismissRequest = { filterOpen = false }) {
                                FacetKind.entries.forEach { kind ->
                                    val count = selectedCounts[kind] ?: 0
                                    DropdownMenuItem(
                                        text = { Text(if (count > 0) "${kind.label} ($count)" else kind.label) },
                                        onClick = {
                                            filterOpen = false
                                            openFacet = kind
                                        },
                                    )
                                }
                                if (hasActiveFilters) {
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("Clear all") },
                                        onClick = {
                                            filterOpen = false
                                            viewModel.clearFilters()
                                        },
                                    )
                                }
                            }
                        }
                    },
                )
                if (state.sync.isSyncing || state.isRefreshing) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        },
        floatingActionButton = {
            when {
                // Move by default; the arrow also offers Add To Story Arc when arcs are available (#129).
                state.isInSelectionMode -> {
                    // Price Check is for one comic the catalog has identified.
                    val priceCheckable = state.selectedEntries.singleOrNull()
                        ?.let { id -> state.comicBookCollectionEntries.firstOrNull { it.id == id && it.comicBook != null } }
                    SelectionActionButton(
                        picked = pickedSelectionAction,
                        selectedCount = state.selectedEntries.size,
                        actions = buildList {
                            add(SelectionAction.MOVE)
                            if (storyArcs != null) add(SelectionAction.ADD_TO_STORY_ARC)
                            if (onPriceCheck != null && priceCheckable != null) add(SelectionAction.PRICE_CHECK)
                        },
                        onAction = { action ->
                            when (action) {
                                SelectionAction.MOVE -> showMultiMoveSheet = true

                                SelectionAction.ADD_TO_STORY_ARC -> arcSheet.open(state.selectedEntries)

                                // Price Check opens a dialog of its own for the comic, so it's done with the selection (FIX-94).
                                SelectionAction.PRICE_CHECK -> priceCheckable?.let { entry ->
                                    viewModel.deselect(listOf(entry.id))
                                    onPriceCheck?.invoke(entry)
                                }
                            }
                        },
                    )
                }

                // The buttons would cover Drop here.
                isCarryingDivider -> Unit

                activeContainer != null || onScan != null -> ComicBookCollectionFabs(
                    onAddDivider = dividerBox?.let { { dividerDialog = DividerDialog.Add(if (state.boxItems.isEmpty()) 0 else boxPosition) } },
                    // Only inside a container, where a looked-up comic is added (FEAT-35).
                    onAddManually = onAddManually.takeIf { activeContainer != null },
                    onScan = onScan,
                )
            }
        },
        // The bottom bar, so the floating selection button sits above Deselect All rather than over it (FIX-92).
        bottomBar = {
            if (state.isInSelectionMode) {
                SelectionBar(selectedCount = state.selectedEntries.size, onDeselectAll = viewModel::clearSelection)
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            // The same search bar as the shelves', with the same query language and suggestions (FIX-78). It starts
            // from the search this library screen was left with; typing is kept in the bar from then on.
            ShelfSearchBar(
                initialText = remember { viewModel.currentFilter.text },
                search = state.search,
                onTextChange = viewModel::setText,
                onScan = null,
                modifier = Modifier.fillMaxWidth(),
            )

            state.syncBanner?.let { banner ->
                Text(
                    banner,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (state.sync.isServerReachable) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                )
            }

            if (state.pendingCount > 0 && state.sync.isServerReachable) {
                Text(
                    "Processing ${state.pendingCount} comic(s)…",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }

            // A box with only dividers in it still shows them (FEAT-47).
            val nothingToShow = if (showsBox) state.boxItems.isEmpty() else state.comicBookCollectionEntries.isEmpty()
            val isContainerSyncing = activeContainer != null && activeContainer.id in syncingContainerIds
            // The sync banner above says so already when there is one.
            if (isContainerSyncing && !nothingToShow && state.syncBanner == null) {
                Text(
                    "Syncing comics…",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                )
            }
            if (nothingToShow) {
                CenteredMessage(
                    nothingToShowMessage(activeContainer?.name, isContainerSyncing, state.totalInCollection, state.sync),
                    Modifier.weight(1f),
                )
            } else if (showsBox) {
                BoxBrowseContent(
                    items = state.boxItems,
                    onOpenComic = onOpenComic,
                    onMoveEntry = { moveSheetEntry = it },
                    onRemove = { viewModel.remove(it) },
                    onOpenDiagnostics = { entry -> diagnosticEntry = entry },
                    pendingComicBookCollectionEntryIds = state.pendingMoveEntries,
                    isSelectionMode = state.isInSelectionMode,
                    selectedComicBookCollectionEntryIds = state.selectedEntries,
                    onEnterSelection = { viewModel.enterSelectionMode(it) },
                    onToggleSelection = { viewModel.toggleSelection(it) },
                    arcsOn = { entry -> arcsState?.arcsOn(entry).orEmpty() },
                    onEditDivider = { divider: ComicBookDivider -> dividerDialog = DividerDialog.Edit(divider) }.takeIf { dividerBox != null },
                    onMoveDivider = { divider: ComicBookDivider, position: Int -> viewModel.moveDivider(divider.id, position) }.takeIf { dividerBox != null },
                    onCurrentIndexChange = { boxPosition = it },
                    onCarryingChange = { isCarryingDivider = it },
                    modifier = Modifier.weight(1f),
                )
            } else {
                // A timeline scroll bar on the right, by the top sort level, while the grid scrolls (FEAT-43).
                val gridState = rememberLazyGridState()
                // The first comic of the segment the grid is in, marked in its segment's color while the bar shows.
                var segmentStart by remember { mutableStateOf<SegmentStart?>(null) }
                Box(Modifier.weight(1f)) {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = coverSize.gridMinDp.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        state = gridState,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(state.comicBookCollectionEntries, key = { _, entry -> entry.id.value }) { index, entry ->
                            ComicBookCollectionTile(
                                entry,
                                onClick = {
                                    if (state.isInSelectionMode) {
                                        viewModel.toggleSelection(entry.id)
                                    } else {
                                        entry.comicBook?.let { onOpenComic(it.id) }
                                    }
                                },
                                onLongClick = {
                                    if (state.isInSelectionMode) {
                                        viewModel.toggleSelection(entry.id)
                                    } else {
                                        viewModel.enterSelectionMode(entry.id)
                                    }
                                },
                                selectionIndex = state.selectedEntries.indexOf(entry.id),
                                isSelectionMode = state.isInSelectionMode,
                                isPendingMove = entry.id in state.pendingMoveEntries,
                                onDismiss = if (!state.isInSelectionMode && entry.comicBook == null) {
                                    { viewModel.remove(entry.id) }
                                } else {
                                    null
                                },
                                onOpenDiagnostics = if (!state.isInSelectionMode && entry.comicBook == null && !entry.isQueuedOnDevice) {
                                    { diagnosticEntry = entry }
                                } else {
                                    null
                                },
                                arcs = arcsState?.arcsOn(entry).orEmpty(),
                                segmentColor = segmentStart?.takeIf { it.index == index }?.color,
                            )
                        }
                    }
                    TimelineScrollbar(
                        gridState = gridState,
                        itemCount = state.comicBookCollectionEntries.size,
                        timeline = state.timeline,
                        modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                        onSegmentStartChange = { segmentStart = it },
                    )
                }
            }
            MetronAttribution(Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        }
    }

    openFacet?.let { kind ->
        val facets = state.facets
        when (kind) {
            FacetKind.SERIES -> FacetPickerDialog(kind.label, facets.series, state.query.filter.seriesIds, viewModel::toggleSeries) { openFacet = null }

            FacetKind.WRITER -> FacetPickerDialog(kind.label, facets.writers, state.query.filter.writerIds, viewModel::toggleWriter) { openFacet = null }

            FacetKind.ARTIST -> FacetPickerDialog(kind.label, facets.artists, state.query.filter.artistIds, viewModel::toggleArtist) { openFacet = null }

            FacetKind.EVENT -> FacetPickerDialog(kind.label, facets.storyArcs, state.query.filter.storyArcs, viewModel::toggleStoryArc) { openFacet = null }

            FacetKind.CHARACTER ->
                FacetPickerDialog(kind.label, facets.characters, state.query.filter.characters, viewModel::toggleCharacter) { openFacet = null }

            FacetKind.PUBLISHER ->
                FacetPickerDialog(kind.label, facets.publishers, state.query.filter.publisherIds, viewModel::togglePublisher) { openFacet = null }
        }
    }

    moveSheetEntry?.let { entryId ->
        MoveToContainerSheet(
            comicBookCollectionEntryId = entryId,
            containers = containers,
            currentContainerId = state.comicBookCollectionEntries.find { it.id == entryId }?.containerId,
            onMove = { id, containerId -> viewModel.moveToContainer(id, containerId) },
            onRemoveFromContainer = { id -> viewModel.removeFromContainer(id) },
            onCreateAndMove = { name, kind -> viewModel.createContainerAndMove(name, kind, entryId) },
            onDismiss = { moveSheetEntry = null },
        )
    }

    val arcSheetFor = arcSheet.entryIds
    if (storyArcs != null && arcsState != null && arcSheetFor != null) {
        UserStoryArcSheet(
            title = if (arcSheetFor.size == 1) "Arcs for this comic" else "Arcs for ${arcSheetFor.size} comics",
            choices = arcsState.choicesFor(arcSheetFor),
            busyArcIds = arcsState.busyArcIds,
            // Once an arc is saved to them, these comics are done with (FIX-94); others picked since stay picked.
            onToggle = { arc -> storyArcs.toggle(arc.id, arcSheetFor) { viewModel.deselect(arcSheetFor) } },
            onNewArc = {
                arcSheet.leaveForArcsPage()
                onBrowseArcs()
            },
            onDismiss = arcSheet::close,
        )
    }

    if (showMultiMoveSheet) {
        MultiMoveDialog(
            containers = containers,
            selectedCount = state.selectedEntries.size,
            onMoveToContainer = { containerId ->
                viewModel.moveSelectedTo(containerId)
                showMultiMoveSheet = false
            },
            onDismiss = { showMultiMoveSheet = false },
        )
    }

    diagnosticEntry?.let { entry ->
        ComicBookDiagnosticsDialog(
            entry = entry,
            nowMillis = nowMillis,
            onRemove = {
                viewModel.remove(entry.id)
                diagnosticEntry = null
            },
            onRescan = onScan,
            onLinkByHand = onLinkByHand?.let { link ->
                {
                    diagnosticEntry = null
                    link(entry)
                }
            },
            onDismiss = { diagnosticEntry = null },
        )
    }

    dividerDialog?.let { dialog ->
        val editing = (dialog as? DividerDialog.Edit)?.divider
        ComicBookDividerDialog(
            divider = editing,
            onSave = { draft ->
                when (dialog) {
                    is DividerDialog.Add -> viewModel.addDivider(draft, dialog.position)
                    is DividerDialog.Edit -> viewModel.editDivider(dialog.divider.id, draft)
                }
                dividerDialog = null
            },
            onRemove = editing?.let { divider ->
                {
                    viewModel.removeDivider(divider.id)
                    dividerDialog = null
                }
            },
            onDismiss = { dividerDialog = null },
        )
    }

    if (showSortDialog) {
        SortDialog(
            current = state.userSortSpec,
            onApply = { spec ->
                viewModel.applyUserSort(spec)
                showSortDialog = false
            },
            onDismiss = { showSortDialog = false },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ComicBookCollectionTile(
    entry: ComicBookCollectionEntry,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    /** -1 = not selected; ≥ 0 = selection order (0-based, shown as N+1) */
    selectionIndex: Int = -1,
    isSelectionMode: Boolean = false,
    isPendingMove: Boolean = false,
    onDismiss: (() -> Unit)? = null,
    onOpenDiagnostics: (() -> Unit)? = null,
    /** Arcs on the user's list this comic is in, shown as dots on its cover (FEAT-33). */
    arcs: List<UserStoryArc> = emptyList(),
    /** The timeline segment's color when this comic starts the segment the grid is in (FEAT-43); null otherwise. */
    segmentColor: Color? = null,
) {
    val comic = entry.comicBook
    val segmentBorder by animateColorAsState(segmentColor ?: Color.Transparent)
    val colorKey = entry.id.value.hashCode()
    val isSelected = selectionIndex >= 0
    Box {
        Column(
            Modifier
                .combinedClickable(
                    enabled = true,
                    onClick = {
                        if (isSelectionMode) {
                            onClick() // always toggle in selection mode
                        } else if (comic != null) {
                            onClick()
                        } else {
                            onOpenDiagnostics?.invoke()
                        }
                    },
                    onLongClick = onLongClick,
                )
                .graphicsLayer {
                    if (isPendingMove) {
                        colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
                        alpha = 0.6f
                    }
                },
        ) {
            // A thin outline in the segment's color fades in on the comic that starts it, and out as the grid moves on.
            Box(Modifier.border(SegmentStartBorder, segmentBorder, RoundedCornerShape(4.dp))) {
                when {
                    comic != null -> CoverImage(comic.coverA.imageUrl, contentDescription = comic.displayTitle)
                    else -> PendingCover(PendingScanStatus.of(entry) ?: PendingScanStatus.PROCESSING, entry.scannedBarcode, colorKey)
                }
                StoryArcBadges(arcs, Modifier.align(Alignment.BottomStart).padding(4.dp))
                if (entry.isLinkedByHand) LinkedByHandBadge(Modifier.align(Alignment.TopStart).padding(4.dp))
            }
            onDismiss?.let { dismiss ->
                TextButton(onClick = dismiss, modifier = Modifier.padding(top = 2.dp)) { Text("Remove") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                Text(
                    comic?.let { "#${it.issueNumber.raw}" } ?: "—",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                entry.ownedCoverName?.let { Badge { Text("Variant") } }
                if (entry.copyCount > 1) Badge { Text("×${entry.copyCount}") }
            }
            entry.containerName?.let { name ->
                Badge(containerColor = MaterialTheme.colorScheme.secondaryContainer) { Text(name) }
            }
            Text(
                comic?.series?.displayName ?: "Unknown",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // Semi-transparent primary tint over the whole tile when selected
        if (isSelected) {
            Box(Modifier.matchParentSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)))
        }
        // Selection badge: filled circle with 1-based selection number
        if (isSelected) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "${selectionIndex + 1}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
    }
}

// ── Comic book diagnostics dialog (FEAT-22) ───────────────────────────────────

@Composable
internal fun ComicBookDiagnosticsDialog(
    entry: ComicBookCollectionEntry,
    nowMillis: () -> Long,
    onRemove: () -> Unit,
    onRescan: (() -> Unit)?,
    onDismiss: () -> Unit,
    /** Offered once Metron hasn't matched the barcode (FIX-93). */
    onLinkByHand: (() -> Unit)? = null,
) {
    val capturedNow = remember { nowMillis() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Still Processing") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DiagRow("Barcode", entry.scannedBarcode)
                DiagRow("Digits", entry.scannedBarcode.length.toString())
                DiagRow(
                    "Status",
                    when (entry.state) {
                        ComicBookCollectionEntryLifecycleState.PENDING -> "Waiting for catalog lookup"
                        ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED -> "Not found in catalog"
                        else -> entry.state.name
                    },
                )
                DiagRow("Scanned", relativeTime(entry.addedAtEpochMillis, capturedNow))
                if (entry.state == ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED) {
                    Text(
                        "This barcode wasn't matched in the Metron catalog after retries. " +
                            "If only 12 digits were captured, try re-scanning for a full 17-digit read.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    // Metron's barcode for the issue may be mistyped or missing: pick the issue yourself (FIX-93).
                    onLinkByHand?.let { link -> TextButton(onClick = link) { Text("Link to a Metron issue…") } }
                }
            }
        },
        confirmButton = {
            if (onRescan != null) {
                TextButton(onClick = {
                    onRemove()
                    onRescan()
                }) { Text("Re-scan") }
            }
            TextButton(onClick = onRemove) { Text("Remove") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun DiagRow(
    label: String,
    value: String,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}

// ── Entry sort dialog (FEAT-26b) ──────────────────────────────────────────────

@Composable
private fun SortDialog(
    current: ComicBookCollectionSortSpec?,
    onApply: (ComicBookCollectionSortSpec?) -> Unit,
    onDismiss: () -> Unit,
) {
    var levels by remember(current) {
        mutableStateOf(current?.levels?.toMutableList() ?: mutableListOf())
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sort entries") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (levels.isEmpty()) {
                    Text(
                        "No custom sort active. Using default order.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                levels.forEachIndexed { i, level ->
                    SortLevelRow(
                        level = level,
                        label = if (i == 0) "Sort by" else "Then by",
                        onUpdate = { newLevel -> levels = levels.toMutableList().also { it[i] = newLevel } },
                        onRemove = { levels = levels.toMutableList().also { it.removeAt(i) } },
                    )
                }
                if (levels.size < 3) {
                    TextButton(
                        onClick = { levels = levels.toMutableList().also { it.add(ComicBookCollectionSortLevel(ComicBookCollectionSortField.TITLE)) } },
                    ) { Text("+ Add level") }
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = { onApply(null) }) { Text("Clear") }
                TextButton(onClick = { onApply(ComicBookCollectionSortSpec(levels).takeIf { it.levels.isNotEmpty() }) }) { Text("Apply") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun SortLevelRow(
    level: ComicBookCollectionSortLevel,
    label: String,
    onUpdate: (ComicBookCollectionSortLevel) -> Unit,
    onRemove: () -> Unit,
) {
    var fieldOpen by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(44.dp))
        Box(Modifier.weight(1f)) {
            TextButton(onClick = { fieldOpen = true }) { Text(level.field.label) }
            DropdownMenu(expanded = fieldOpen, onDismissRequest = { fieldOpen = false }) {
                ComicBookCollectionSortField.entries.forEach { field ->
                    DropdownMenuItem(
                        text = { Text(field.label) },
                        onClick = {
                            fieldOpen = false
                            onUpdate(level.copy(field = field))
                        },
                    )
                }
            }
        }
        TextButton(onClick = { onUpdate(level.copy(ascending = !level.ascending)) }) {
            Text(if (level.ascending) "↑ Asc" else "↓ Desc")
        }
        TextButton(onClick = onRemove) { Text("✕") }
    }
}

// ── Multi-move dialog ─────────────────────────────────────────────────────────

@Composable
private fun MultiMoveDialog(
    containers: List<Container>,
    selectedCount: Int,
    onMoveToContainer: (ContainerId) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Move $selectedCount comic${if (selectedCount == 1) "" else "s"} to…") },
        text = {
            if (containers.isEmpty()) {
                Text(
                    "No containers yet. Create one on the home screen first.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                LazyColumn(Modifier.height(300.dp)) {
                    items(containers) { container ->
                        val capacity = container.capacity
                        val isFull = capacity != null && container.entryCount >= capacity
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !isFull) { onMoveToContainer(container.id) }
                                .padding(vertical = 12.dp, horizontal = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                Text(container.name, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "${container.entryCount}${if (capacity != null) "/$capacity" else ""} comics",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = fillLabelColorOnSurface(container) ?: MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (isFull) {
                                Text(
                                    "Full",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun <K> FacetPickerDialog(
    title: String,
    facets: List<Facet<K>>,
    selected: Set<K>,
    onToggle: (K) -> Unit,
    onDismiss: () -> Unit,
) {
    var search by remember { mutableStateOf("") }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        title = { Text("Filter by $title") },
        text = {
            Column {
                SearchTextField(search, { search = it }, placeholder = "Search ${title.lowercase()}")
                androidx.compose.foundation.lazy.LazyColumn(Modifier.padding(top = 8.dp)) {
                    val visible = facets.filter { it.label.contains(search, ignoreCase = true) }
                    items(visible.size) { index ->
                        val facet = visible[index]
                        Row(
                            Modifier.fillMaxWidth().clickable { onToggle(facet.key) }.padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text((if (facet.key in selected) "✓ " else "") + facet.label, modifier = Modifier.weight(1f))
                            Text("${facet.count}", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        },
    )
}

/** The divider dialog on the box view (FEAT-47). */
private sealed interface DividerDialog {
    /** A new divider, to go at [position]: in front of the page showing. */
    data class Add(val position: Int) : DividerDialog

    data class Edit(val divider: ComicBookDivider) : DividerDialog
}

/** The library's title with its count: "Longbox · 1024". */
internal fun collectionTitle(totalInCollection: Int): String = "Longbox · $totalInCollection"

/**
 * Whether the library's title steps down to a smaller size: from [SMALLER_TITLE_FROM] comics, the four-digit
 * count no longer fits beside the top bar's buttons on a phone (FIX-95).
 */
internal fun shrinksCollectionTitle(totalInCollection: Int): Boolean = totalInCollection >= SMALLER_TITLE_FROM

/** The collection size at which the title's count gets its fourth digit. */
internal const val SMALLER_TITLE_FROM = 1000

/** Digital Blue's place in [LongboxRainbow]. */
private const val DIGITAL_BLUE = 1

/** Tangerine's place in [LongboxRainbow]: across the color wheel from the blue and purple buttons beside it. */
private const val TANGERINE = 4

/** Room for three big buttons stacked, clear of the bar and the search bar. */
private val STACKED_BUTTONS_MIN_HEIGHT = 480.dp

/** How thick the outline on the comic that starts the timeline segment is (FEAT-43). */
private val SegmentStartBorder = 2.dp
