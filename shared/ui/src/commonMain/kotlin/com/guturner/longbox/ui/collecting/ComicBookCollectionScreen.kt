package com.guturner.longbox.ui.collecting

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFloatingActionButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.logging.entities.AppLoggerEntry
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSortField
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortLevel
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.entities.Facet
import com.guturner.longbox.presentation.collecting.views.ComicBookCollectionViewModel
import com.guturner.longbox.ui.ThemeMode
import com.guturner.longbox.ui.components.CenteredMessage
import com.guturner.longbox.ui.components.CoverImage
import com.guturner.longbox.ui.components.CoverSize
import com.guturner.longbox.ui.components.MetronAttribution
import com.guturner.longbox.ui.components.PendingCover
import com.guturner.longbox.ui.components.RainbowStripe
import com.guturner.longbox.ui.sorting.MoveToContainerSheet

private enum class FacetKind(val label: String) {
    SERIES("Title"),
    WRITER("Writer"),
    ARTIST("Artist"),
    EVENT("Event"),
    PUBLISHER("Publisher"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ComicBookCollectionScreen(
    viewModel: ComicBookCollectionViewModel,
    activeContainer: Container?,
    onBack: () -> Unit,
    onOpenComic: (ComicBookId) -> Unit,
    onScan: (() -> Unit)?,
    onAddManually: () -> Unit,
    coverSize: CoverSize,
    onCoverSizeChange: (CoverSize) -> Unit,
    containers: List<Container> = emptyList(),
    nowMillis: () -> Long = { 0L },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var openFacet by remember { mutableStateOf<FacetKind?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var filterOpen by remember { mutableStateOf(false) }
    var moveSheetEntry by remember { mutableStateOf<ComicBookCollectionEntryId?>(null) }
    var showMultiMoveSheet by remember { mutableStateOf(false) }
    var diagnosticEntry by remember { mutableStateOf<ComicBookCollectionEntry?>(null) }
    var showSortDialog by remember { mutableStateOf(false) }
    val selectedCounts = mapOf(
        FacetKind.SERIES to state.query.filter.seriesIds.size,
        FacetKind.WRITER to state.query.filter.writerIds.size,
        FacetKind.ARTIST to state.query.filter.artistIds.size,
        FacetKind.EVENT to state.query.filter.storyArcIds.size,
        FacetKind.PUBLISHER to state.query.filter.publisherIds.size,
    )
    val hasActiveFilters = !state.query.filter.isEmpty
    // Box view is the default when browsing a specific container; grid otherwise.
    var boxView by remember(activeContainer) { mutableStateOf(activeContainer != null) }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it.text)
            viewModel.dismissMessage()
        }
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            activeContainer?.name ?: "Longbox · ${state.totalInCollection}",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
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
                        // Sort button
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
                        // Hamburger menu (operational actions only)
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.Menu, contentDescription = "Menu")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Manual UPC Lookup") },
                                onClick = {
                                    menuOpen = false
                                    onAddManually()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Browse by arc / event") },
                                onClick = {
                                    menuOpen = false
                                    openFacet = FacetKind.EVENT
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Refresh") },
                                onClick = {
                                    menuOpen = false
                                    viewModel.refresh()
                                },
                            )
                            if (state.comicBookCollectionEntries.any { it.comicBook == null }) {
                                DropdownMenuItem(
                                    text = { Text("Remove all unresolved") },
                                    onClick = {
                                        menuOpen = false
                                        viewModel.removeAllUnresolved()
                                    },
                                )
                            }
                            if (activeContainer != null && state.userSortSpec != null) {
                                DropdownMenuItem(
                                    text = { Text("Save order") },
                                    onClick = {
                                        menuOpen = false
                                        viewModel.saveEntryOrder(activeContainer.id)
                                    },
                                )
                            }
                        }
                    },
                )
                RainbowStripe()
                if (state.sync.isSyncing || state.isRefreshing) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        },
        floatingActionButton = {
            when {
                state.isInSelectionMode -> ExtendedFloatingActionButton(
                    onClick = { showMultiMoveSheet = true },
                ) { Text("Move ${state.selectedEntries.size}") }

                onScan != null -> LargeFloatingActionButton(onClick = onScan) { Text("Scan") }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = state.query.filter.text,
                onValueChange = viewModel::setText,
                placeholder = { Text("Search title, creator, event") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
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

            if (state.comicBookCollectionEntries.isEmpty()) {
                val message = when {
                    activeContainer != null -> "No comics in ${activeContainer.name} yet.\nScan a barcode to add your first comic."
                    state.totalInCollection == 0 -> "Your longbox is empty.\nScan a barcode to add your first comic."
                    else -> "No comics match these filters."
                }
                CenteredMessage(message, Modifier.weight(1f))
            } else if (boxView && activeContainer != null) {
                BoxBrowseContent(
                    entries = state.comicBookCollectionEntries,
                    onOpenComic = onOpenComic,
                    onMoveEntry = { moveSheetEntry = it },
                    onRemove = { viewModel.remove(it) },
                    onOpenDiagnostics = { entry -> diagnosticEntry = entry },
                    pendingComicBookCollectionEntryIds = state.pendingMoveEntries,
                    isSelectionMode = state.isInSelectionMode,
                    selectedComicBookCollectionEntryIds = state.selectedEntries,
                    onEnterSelection = { viewModel.enterSelectionMode(it) },
                    onToggleSelection = { viewModel.toggleSelection(it) },
                    modifier = Modifier.weight(1f),
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = coverSize.gridMinDp.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    items(state.comicBookCollectionEntries, key = { it.id.value }) { entry ->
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
                        )
                    }
                }
            }
            if (state.isInSelectionMode) {
                HorizontalDivider()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${state.selectedEntries.size} selected — tap Move to continue",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = viewModel::clearSelection) { Text("Cancel") }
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

            FacetKind.EVENT -> FacetPickerDialog(kind.label, facets.storyArcs, state.query.filter.storyArcIds, viewModel::toggleStoryArc) { openFacet = null }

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
            onDismiss = { diagnosticEntry = null },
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
private fun ComicBookCollectionTile(
    entry: ComicBookCollectionEntry,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    /** -1 = not selected; ≥ 0 = selection order (0-based, shown as N+1) */
    selectionIndex: Int = -1,
    isSelectionMode: Boolean = false,
    isPendingMove: Boolean = false,
    onDismiss: (() -> Unit)? = null,
    onOpenDiagnostics: (() -> Unit)? = null,
) {
    val comic = entry.comicBook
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
            when {
                comic != null -> CoverImage(comic.coverA.imageUrl, contentDescription = comic.displayTitle)
                entry.isQueuedOnDevice -> PendingCover("Saved offline\n${entry.scannedBarcode}", colorKey)
                entry.state == ComicBookCollectionEntryLifecycleState.PENDING -> PendingCover("Still Processing\n${entry.scannedBarcode}", colorKey)
                else -> PendingCover("Still Processing\n${entry.scannedBarcode}", colorKey, spinning = false)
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

// ── Relative-time helper ──────────────────────────────────────────────────────

private fun relativeTime(
    epochMillis: Long,
    nowMillis: Long,
): String {
    val diff = nowMillis - epochMillis
    return when {
        diff < 60_000L -> "just now"
        diff < 3_600_000L -> "${diff / 60_000L}m ago"
        diff < 86_400_000L -> "${diff / 3_600_000L}h ago"
        else -> "${diff / 86_400_000L}d ago"
    }
}

// ── Comic book diagnostics dialog (FEAT-22) ───────────────────────────────────

@Composable
private fun ComicBookDiagnosticsDialog(
    entry: ComicBookCollectionEntry,
    nowMillis: () -> Long,
    onRemove: () -> Unit,
    onRescan: (() -> Unit)?,
    onDismiss: () -> Unit,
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

// ── App settings dialog (FEAT-13) ─────────────────────────────────────────────

@Composable
internal fun AppSettingsDialog(
    coverSize: CoverSize,
    themeMode: ThemeMode,
    onCoverSizeChange: (CoverSize) -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings") },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Cover size", style = MaterialTheme.typography.labelMedium)
                CoverSize.entries.forEach { size ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onCoverSizeChange(size) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = coverSize == size, onClick = { onCoverSizeChange(size) })
                        Text(size.label, Modifier.padding(start = 4.dp))
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Theme", style = MaterialTheme.typography.labelMedium)
                ThemeMode.entries.forEach { mode ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onThemeModeChange(mode) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = themeMode == mode, onClick = { onThemeModeChange(mode) })
                        Text(mode.label, Modifier.padding(start = 4.dp))
                    }
                }
            }
        },
    )
}

// ── Log viewer dialog (FEAT-12) ───────────────────────────────────────────────

@Composable
internal fun LogViewerDialog(
    entries: List<AppLoggerEntry>,
    onDismiss: () -> Unit,
) {
    val capturedNow = remember { entries.lastOrNull()?.addedAtEpochMillis?.plus(1) ?: 0L }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("App logs (${entries.size})") },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        text = {
            if (entries.isEmpty()) {
                Text("No log entries yet.", style = MaterialTheme.typography.bodySmall)
            } else {
                LazyColumn(Modifier.height(360.dp)) {
                    items(entries.reversed()) { e ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                e.logLevel.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = when (e.logLevel) {
                                    'E' -> MaterialTheme.colorScheme.error
                                    'W' -> MaterialTheme.colorScheme.tertiary
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.width(12.dp),
                            )
                            Text(
                                relativeTime(e.addedAtEpochMillis, capturedNow),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(60.dp),
                            )
                            Text(
                                "[${e.tag}] ${e.message}",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        },
    )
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
                        val capacity = when (container.kind) {
                            ContainerKind.STACK -> null
                            ContainerKind.SHORT_BOX -> 100
                            ContainerKind.LONG_BOX -> 250
                        }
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
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                OutlinedTextField(search, { search = it }, singleLine = true, placeholder = { Text("Search") })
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
