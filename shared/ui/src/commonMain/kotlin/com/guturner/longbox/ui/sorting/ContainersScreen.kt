package com.guturner.longbox.ui.sorting

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.labeling.constants.ContainerLabelLogo
import com.guturner.longbox.domain.labeling.constants.ContainerLabelTextPosition
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.logging.entities.AppLogger
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.entities.ShelfLayout
import com.guturner.longbox.presentation.marketplace.views.PreferredSellersViewModel
import com.guturner.longbox.presentation.sorting.states.SearchState
import com.guturner.longbox.presentation.sorting.views.ContainerViewModel
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.ThemeMode
import com.guturner.longbox.ui.components.CoverSize
import com.guturner.longbox.ui.components.RainbowStripe
import com.guturner.longbox.ui.logging.LogViewerDialog
import com.guturner.longbox.ui.qrLabelFileName
import com.guturner.longbox.ui.rainbowFor
import com.guturner.longbox.ui.settings.AppSettingsDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import longbox.shared.ui.generated.resources.Res
import longbox.shared.ui.generated.resources.container_longbox_empty
import longbox.shared.ui.generated.resources.container_longbox_full
import longbox.shared.ui.generated.resources.container_longbox_half
import longbox.shared.ui.generated.resources.container_shortbox_empty
import longbox.shared.ui.generated.resources.container_shortbox_full
import longbox.shared.ui.generated.resources.container_shortbox_half
import longbox.shared.ui.generated.resources.container_stack_medium
import longbox.shared.ui.generated.resources.container_stack_short
import longbox.shared.ui.generated.resources.container_stack_tall
import longbox.shared.ui.generated.resources.logo_batman
import longbox.shared.ui.generated.resources.logo_conan
import longbox.shared.ui.generated.resources.logo_dc
import longbox.shared.ui.generated.resources.logo_dynamite
import longbox.shared.ui.generated.resources.logo_marvel
import longbox.shared.ui.generated.resources.logo_titan_books
import longbox.shared.ui.generated.resources.longbox_logo
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.painterResource

private val PILL_CORNER = 14.dp
private val PILL_H_PAD = 8.dp
private val PILL_GAP = 6.dp
private val ROW_GAP = 6.dp

/** The hourglass stays readable when the shelves are zoomed far out (FIX-102). */
private val MIN_SYNC_BADGE_SIZE = 14.dp

private data class DragInfo(
    val containerId: ContainerId,
    val startGlobalOffset: Offset,
    val currentGlobalOffset: Offset = startGlobalOffset,
)

/**
 * Returns the flat slot index of the nearest grid slot to [dropGlobal], or null if no slot is on
 * screen. Slots scrolled out of sight sideways report an empty rectangle and are skipped.
 */
internal fun computeNearestSlot(
    dropGlobal: Offset,
    slotPositions: Map<Int, Rect>,
): Int? {
    var best: Int? = null
    var bestDist = Float.MAX_VALUE
    for ((key, rect) in slotPositions) {
        if (rect.width <= 0f || rect.height <= 0f) continue
        val cx = rect.left + rect.width / 2f
        val cy = rect.top + rect.height / 2f
        val dist = (cx - dropGlobal.x) * (cx - dropGlobal.x) + (cy - dropGlobal.y) * (cy - dropGlobal.y)
        if (dist < bestDist) {
            bestDist = dist
            best = key
        }
    }
    return best
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ContainersScreen(
    viewModel: ContainerViewModel,
    onFilterByContainer: (Container) -> Unit,
    coverSize: CoverSize,
    onCoverSizeChange: (CoverSize) -> Unit,
    onBrowseAll: () -> Unit = {},
    onOpenReleases: () -> Unit = {},
    onOpenPullList: () -> Unit = {},
    onOpenHelp: () -> Unit = {},
    onOpenApiMonitor: () -> Unit = {},
    onSignOut: () -> Unit = {},
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeModeChange: (ThemeMode) -> Unit = {},
    /** Makes the Settings → Marketplace section's view model (FEAT-42); null leaves that section out. */
    newPreferredSellersViewModel: (() -> PreferredSellersViewModel)? = null,
    shelfZoom: ShelfZoom = ShelfZoom.DEFAULT,
    onShelfZoomChange: (ShelfZoom) -> Unit = {},
    /** Opens the camera to search by barcode (FEAT-35); null where there's no camera. */
    onScanSearch: (() -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var showCreate by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<Container?>(null) }
    var labelTarget by remember { mutableStateOf<Container?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }

    /** Counts openings of Settings, so each one starts from the server's current seller list. */
    var settingsOpenings by remember { mutableIntStateOf(0) }
    var showLogs by remember { mutableStateOf(false) }
    val platform = LocalPlatform.current
    var dragInfo by remember { mutableStateOf<DragInfo?>(null) }
    // Key: flat slot index (shelf * ShelfLayout.SLOTS_PER_SHELF + place on the shelf)
    val slotPositions = remember { mutableStateMapOf<Int, Rect>() }
    val latestZoom = rememberUpdatedState(shelfZoom)
    val latestOnZoomChange = rememberUpdatedState(onShelfZoomChange)
    var rootOffset by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it.text)
            viewModel.dismissMessage()
        }
    }

    Scaffold(
        topBar = {
            Column(Modifier.statusBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(
                        painter = painterResource(Res.drawable.longbox_logo),
                        contentDescription = "Longbox",
                        modifier = Modifier.size(40.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "Longbox",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { viewModel.refresh() }, enabled = !state.isLoading) {
                        if (state.isLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    IconButton(
                        onClick = {
                            settingsOpenings++
                            showSettings = true
                        },
                    ) {
                        Icon(Icons.Filled.Settings, contentDescription = "Settings", tint = MaterialTheme.colorScheme.onSurface)
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.Menu, contentDescription = "Menu", tint = MaterialTheme.colorScheme.onSurface)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Show All Comics") },
                                onClick = {
                                    menuOpen = false
                                    onBrowseAll()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("New Releases") },
                                onClick = {
                                    menuOpen = false
                                    onOpenReleases()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Pull List") },
                                onClick = {
                                    menuOpen = false
                                    onOpenPullList()
                                },
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("API Monitor") },
                                onClick = {
                                    menuOpen = false
                                    onOpenApiMonitor()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Logs") },
                                onClick = {
                                    menuOpen = false
                                    showLogs = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Help") },
                                onClick = {
                                    menuOpen = false
                                    onOpenHelp()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Sign Out") },
                                onClick = {
                                    menuOpen = false
                                    onSignOut()
                                },
                            )
                            platform.onQuit?.let { quit ->
                                DropdownMenuItem(text = { Text("Quit") }, onClick = quit)
                            }
                        }
                    }
                }
                RainbowStripe()
            }
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreate = true }) {
                Icon(Icons.Filled.Add, contentDescription = "Add container")
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .onGloballyPositioned { rootOffset = it.boundsInWindow().topLeft },
        ) {
            Column(Modifier.fillMaxSize()) {
                ShelfSearchBar(
                    initialText = remember { viewModel.currentSearchText },
                    search = state.search,
                    onTextChange = viewModel::setSearch,
                    onScan = onScanSearch,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.containers.isEmpty() && !state.isLoading) {
                    Column(
                        Modifier.weight(1f).padding(32.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("No stacks or boxes yet.", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Tap + to create your first container.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    // A spare empty shelf at the bottom, to drag a container onto a new shelf.
                    val shelves = (ShelfLayout.shelves(state.slotMap) + listOf(List(ShelfLayout.SLOTS_PER_SHELF) { null }))
                        .map { shelf -> shelf.map { id -> id?.let { state.containersById[it] } } }
                    val shown = slotsShown(shelves, shelfZoom)
                    val shelfScroll = rememberScrollState()
                    val shelfFocus = remember { FocusRequester() }
                    val panScope = rememberCoroutineScope()
                    val dialogOpen = menuOpen || showCreate || renameTarget != null || labelTarget != null || showSettings || showLogs
                    BoxWithConstraints(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .shelfZoomGestures { step ->
                                // The gesture outlives recompositions, so it reads the latest zoom.
                                val zoom = latestZoom.value
                                latestOnZoomChange.value(if (step == ZoomStep.IN) zoom.zoomedIn else zoom.zoomedOut)
                            },
                    ) {
                        val across = shelfZoom.slotsAcross
                        val slotWidth = (maxWidth - PILL_H_PAD * 2 - PILL_GAP * (across - 1)) / across
                        val panStride = with(LocalDensity.current) { (slotWidth + PILL_GAP).roundToPx() }
                        // The arrow keys pan the shelves (FIX-73), so they take the keyboard whenever no menu or
                        // dialog has it. Asked for here, in the same composition as the shelves it focuses.
                        LaunchedEffect(dialogOpen) { if (!dialogOpen) shelfFocus.requestFocus() }
                        // Every shelf is as wide as the longest one; zoomed in, they scroll sideways together,
                        // by swiping, or with the arrow keys one container at a time.
                        Box(
                            Modifier
                                .fillMaxSize()
                                .shelfPanKeys { step ->
                                    panScope.launch {
                                        shelfScroll.animateScrollTo(shelfPanTarget(shelfScroll.value, shelfScroll.maxValue, panStride, step))
                                    }
                                }
                                .focusRequester(shelfFocus)
                                .focusable()
                                .horizontalScroll(shelfScroll),
                        ) {
                            LazyColumn(
                                Modifier.width(slotWidth * shown + PILL_GAP * (shown - 1) + PILL_H_PAD * 2).fillMaxHeight(),
                                contentPadding = PaddingValues(vertical = 4.dp),
                            ) {
                                shelves.forEachIndexed { shelfIdx, slots ->
                                    item(key = "row-$shelfIdx") {
                                        GridRow(
                                            slots = slots.take(shown),
                                            globalSlotOffset = shelfIdx * ShelfLayout.SLOTS_PER_SHELF,
                                            slotWidth = slotWidth,
                                            detail = shelfZoom.detail,
                                            rowColor = rainbowFor(shelfIdx),
                                            draggingId = dragInfo?.containerId,
                                            search = state.search,
                                            syncingIds = state.syncingContainerIds,
                                            onContainerClick = onFilterByContainer,
                                            onRename = { renameTarget = it },
                                            onLabel = { labelTarget = it },
                                            onDelete = { viewModel.deleteContainer(it.id) },
                                            onDragStart = { containerId, globalPos ->
                                                dragInfo = DragInfo(containerId, globalPos)
                                            },
                                            onDragUpdate = { globalPos ->
                                                dragInfo = dragInfo?.copy(currentGlobalOffset = globalPos)
                                            },
                                            onDragEnd = {
                                                val id = dragInfo!!.containerId
                                                val nearest = computeNearestSlot(dragInfo!!.currentGlobalOffset, slotPositions)
                                                viewModel.moveContainerToSlot(id, nearest ?: state.slotMap.size)
                                                dragInfo = null
                                            },
                                            onDragCancel = { dragInfo = null },
                                            onSlotPositioned = { flatSlotIndex, rect ->
                                                slotPositions[flatSlotIndex] = rect
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Ghost pill: snaps to the nearest grid slot during drag.
            dragInfo?.let { drag ->
                val nearest = computeNearestSlot(drag.currentGlobalOffset, slotPositions)
                val snapRect = nearest?.let { slotPositions[it] }
                val snapCenter = snapRect?.center ?: drag.currentGlobalOffset
                val localOffset = snapCenter - rootOffset
                val density = LocalDensity.current
                // The size of a pill at this zoom.
                val ghostSize = with(density) { snapRect?.let { DpSize(it.width.toDp(), it.height.toDp()) } } ?: DpSize(160.dp, shelfZoom.detail.height)
                Box(
                    Modifier
                        .offset {
                            IntOffset(
                                (localOffset.x - ghostSize.width.toPx() / 2).toInt(),
                                (localOffset.y - ghostSize.height.toPx() / 2).toInt(),
                            )
                        }
                        .size(ghostSize)
                        .background(
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                            RoundedCornerShape(PILL_CORNER),
                        )
                        .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(PILL_CORNER)),
                )
            }
        }
    }

    if (showCreate) {
        CreateContainerDialog(
            onCreate = { name, kind ->
                viewModel.createContainer(name, kind)
                showCreate = false
            },
            onDismiss = { showCreate = false },
        )
    }

    renameTarget?.let { target ->
        RenameContainerDialog(
            container = target,
            onRename = { newName ->
                viewModel.renameContainer(target.id, newName)
                renameTarget = null
            },
            onDismiss = { renameTarget = null },
        )
    }

    labelTarget?.let { target ->
        ContainerLabelDialog(
            container = target,
            onSave = { label ->
                viewModel.updateLabel(target.id, label)
                labelTarget = null
            },
            onDismiss = { labelTarget = null },
        )
    }

    if (showSettings) {
        val sellers = newPreferredSellersViewModel?.let { make -> viewModel(key = "preferred-sellers-$settingsOpenings") { make() } }
        AppSettingsDialog(
            coverSize = coverSize,
            themeMode = themeMode,
            onCoverSizeChange = onCoverSizeChange,
            onThemeModeChange = onThemeModeChange,
            onDismiss = { showSettings = false },
            preferredSellers = sellers,
        )
    }

    if (showLogs) {
        val logEntries by AppLogger.logEntryFlow.collectAsState()
        LogViewerDialog(entries = logEntries, onDismiss = { showLogs = false })
    }
}

/** One shelf. */
@Composable
private fun GridRow(
    slots: List<Container?>,
    globalSlotOffset: Int,
    slotWidth: Dp,
    detail: PillDetail,
    rowColor: Color,
    draggingId: ContainerId?,
    search: SearchState,
    syncingIds: Set<ContainerId>,
    onContainerClick: (Container) -> Unit,
    onRename: (Container) -> Unit,
    onLabel: (Container) -> Unit,
    onDelete: (Container) -> Unit,
    onDragStart: (ContainerId, Offset) -> Unit,
    onDragUpdate: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onSlotPositioned: (flatSlotIndex: Int, rect: Rect) -> Unit,
) {
    Row(
        Modifier.padding(horizontal = PILL_H_PAD, vertical = ROW_GAP / 2),
        horizontalArrangement = Arrangement.spacedBy(PILL_GAP),
    ) {
        slots.forEachIndexed { colIdx, container ->
            val flatIndex = globalSlotOffset + colIdx
            if (container != null) {
                ContainerPill(
                    container = container,
                    detail = detail,
                    isDragging = draggingId == container.id,
                    highlighted = search.highlights(container.id),
                    matchCount = search.matchesIn(container.id),
                    isSyncing = container.id in syncingIds,
                    rowColor = rowColor,
                    onClick = { onContainerClick(container) },
                    onRename = { onRename(container) },
                    onLabel = { onLabel(container) },
                    onDelete = { onDelete(container) },
                    onDragStart = { globalPos -> onDragStart(container.id, globalPos) },
                    onDragUpdate = onDragUpdate,
                    onDragEnd = onDragEnd,
                    onDragCancel = onDragCancel,
                    onPositioned = { rect -> onSlotPositioned(flatIndex, rect) },
                    modifier = Modifier.width(slotWidth),
                )
            } else {
                // Empty slot: invisible placeholder tracked for snap-to-grid.
                Box(
                    Modifier
                        .width(slotWidth)
                        .height(detail.height)
                        .onGloballyPositioned { coords ->
                            onSlotPositioned(flatIndex, coords.boundsInWindow())
                        },
                )
            }
        }
    }
}

/** One container on a shelf, showing as much as [detail] has room for. */
@Composable
private fun ContainerPill(
    container: Container,
    detail: PillDetail,
    isDragging: Boolean,
    /** Full colour; false greys it out while a search has no matches in it (FEAT-35). */
    highlighted: Boolean,
    /** How many of a search's matches are in it, shown as a badge; 0 shows none. */
    matchCount: Int,
    /** Its comics are still syncing: an hourglass shows on its picture (FIX-102). */
    isSyncing: Boolean,
    rowColor: Color,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onLabel: () -> Unit,
    onDelete: () -> Unit,
    onDragStart: (Offset) -> Unit,
    onDragUpdate: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onPositioned: (Rect) -> Unit,
    modifier: Modifier = Modifier,
) {
    var pillGlobalPos by remember { mutableStateOf(Offset.Zero) }
    var dragAccum by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = modifier
            .height(detail.height)
            .searchDimmed(highlighted)
            .clip(RoundedCornerShape(PILL_CORNER))
            .background(rowColor.copy(alpha = if (isDragging) 0.4f else 1f))
            .clickable(onClick = onClick)
            .onGloballyPositioned { coords ->
                val bounds = coords.boundsInWindow()
                pillGlobalPos = bounds.topLeft
                onPositioned(bounds)
            }
            .pointerInput(container.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { localOffset ->
                        dragAccum = Offset.Zero
                        onDragStart(pillGlobalPos + localOffset)
                    },
                    onDrag = { _, amount ->
                        dragAccum += amount
                        onDragUpdate(pillGlobalPos + dragAccum)
                    },
                    onDragEnd = {
                        onDragEnd()
                        dragAccum = Offset.Zero
                    },
                    onDragCancel = {
                        onDragCancel()
                        dragAccum = Offset.Zero
                    },
                )
            },
    ) {
        if (detail.vertical) {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                ContainerPicture(container, detail.pictureSize, isSyncing)
                ContainerName(container, detail.nameSize, TextAlign.Center)
                FillLabel(container, compactCount(container), Color.White.copy(alpha = 0.8f))
            }
            if (detail.showMenu) {
                PillMenu(onRename, onLabel, onDelete, Modifier.align(Alignment.TopEnd))
            }
        } else {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.padding(start = 8.dp)) { ContainerPicture(container, detail.pictureSize, isSyncing) }
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    ContainerName(container, detail.nameSize, TextAlign.Start)
                    if (detail.showKind) {
                        Text(
                            kindLabel(container.kind),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.75f),
                        )
                    }
                    if (detail.showFill) {
                        ContainerFill(container)
                    } else {
                        FillLabel(container, compactCount(container))
                    }
                }
                if (detail.showMenu) PillMenu(onRename, onLabel, onDelete)
            }
        }
        if (matchCount > 0) {
            Badge(
                Modifier.align(if (detail.vertical) Alignment.TopStart else Alignment.TopEnd).padding(4.dp),
                containerColor = MaterialTheme.colorScheme.primary,
            ) { Text("$matchCount", modifier = Modifier.semantics { contentDescription = "$matchCount matches" }) }
        }
    }
}

/** The container's picture, which fills up as the container does, with its label's logo and, while [isSyncing], an hourglass as badges. */
@Composable
private fun ContainerPicture(
    container: Container,
    size: Dp,
    isSyncing: Boolean,
) {
    Box {
        Image(
            painter = painterResource(containerImageRes(container.kind, container.entryCount)),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(size),
        )
        val logoSlug = container.label?.logo
        if (logoSlug != null) {
            Image(
                painter = painterResource(logoDrawableRes(logoSlug)),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .size(size * 0.45f)
                    .align(Alignment.BottomEnd)
                    .clip(CircleShape)
                    .background(Color.White)
                    .padding(2.dp),
            )
        }
        if (isSyncing) {
            Icon(
                Icons.Filled.HourglassTop,
                contentDescription = "Syncing comics",
                tint = Color.White,
                modifier = Modifier
                    .size((size * 0.45f).coerceAtLeast(MIN_SYNC_BADGE_SIZE))
                    .align(Alignment.TopEnd)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.7f))
                    .padding(2.dp),
            )
        }
    }
}

@Composable
private fun ContainerName(
    container: Container,
    size: NameSize,
    align: TextAlign,
) {
    Text(
        container.name,
        style = when (size) {
            NameSize.LARGE -> MaterialTheme.typography.titleMedium
            NameSize.MEDIUM -> MaterialTheme.typography.bodyMedium
            NameSize.SMALL -> MaterialTheme.typography.labelMedium
            NameSize.TINY -> MaterialTheme.typography.labelSmall
        },
        fontWeight = FontWeight.Bold,
        color = Color.White,
        textAlign = align,
        maxLines = if (size == NameSize.LARGE) 2 else 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** How full the container is: a bar and "108/150 · 72%" for a box, just the count for a stack. */
@Composable
private fun ContainerFill(container: Container) {
    Column(Modifier.padding(top = 2.dp, end = 4.dp)) {
        fillFraction(container)?.let { fraction ->
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                color = Color.White,
                trackColor = Color.White.copy(alpha = 0.3f),
            )
        }
        FillLabel(container, fillText(container))
    }
}

/**
 * A pill's comic count, in [color] while there's room. From 80% full it turns amber and from 95%
 * red (FIX-72), on a dark chip so it reads on every row colour, yellow and red rows included.
 */
@Composable
private fun FillLabel(
    container: Container,
    text: String,
    color: Color = Color.White,
) {
    val warning = fillLabelColor(container.fillLevel, onDark = true)
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = warning ?: color,
        fontWeight = if (warning != null) FontWeight.Bold else null,
        maxLines = 1,
        modifier = if (warning != null) {
            Modifier.background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp)
        } else {
            Modifier
        },
    )
}

/** Rename, label and remove. */
@Composable
private fun PillMenu(
    onRename: () -> Unit,
    onLabel: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Box(modifier) {
        IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(32.dp)) {
            Icon(
                Icons.Filled.MoreVert,
                contentDescription = "Options",
                tint = Color.White.copy(alpha = 0.8f),
                modifier = Modifier.size(16.dp),
            )
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text("Rename") },
                onClick = {
                    menuOpen = false
                    onRename()
                },
            )
            DropdownMenuItem(
                text = { Text("Label") },
                onClick = {
                    menuOpen = false
                    onLabel()
                },
            )
            DropdownMenuItem(
                text = { Text("Remove") },
                onClick = {
                    menuOpen = false
                    onDelete()
                },
            )
        }
    }
}

private fun containerImageRes(
    kind: ContainerKind,
    entryCount: Int,
) = when (kind) {
    ContainerKind.STACK -> when {
        entryCount >= 25 -> Res.drawable.container_stack_tall
        entryCount >= 10 -> Res.drawable.container_stack_medium
        else -> Res.drawable.container_stack_short
    }

    ContainerKind.SHORT_BOX -> when {
        entryCount == 0 -> Res.drawable.container_shortbox_empty
        entryCount.toFloat() / checkNotNull(kind.capacity) >= 0.75f -> Res.drawable.container_shortbox_full
        else -> Res.drawable.container_shortbox_half
    }

    ContainerKind.LONG_BOX -> when {
        entryCount.toFloat() / checkNotNull(kind.capacity) >= 0.75f -> Res.drawable.container_longbox_full
        entryCount.toFloat() / checkNotNull(kind.capacity) >= 0.25f -> Res.drawable.container_longbox_half
        else -> Res.drawable.container_longbox_empty
    }
}

private fun kindLabel(kind: ContainerKind) = when (kind) {
    ContainerKind.STACK -> "Stack"
    ContainerKind.SHORT_BOX -> "Short Box"
    ContainerKind.LONG_BOX -> "Long Box"
}

@Composable
internal fun CreateContainerDialog(
    onCreate: (String, ContainerKind) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(ContainerKind.SHORT_BOX) }

    val options = listOf(
        ContainerKind.STACK to "Stack",
        ContainerKind.SHORT_BOX to "Short Box (up to 150 comics)",
        ContainerKind.LONG_BOX to "Long Box (up to 300 comics)",
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.width(CONTAINER_NAME_DIALOG_WIDTH).testTag(CREATE_CONTAINER_DIALOG_TAG),
        title = { Text("New container") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    supportingText = { OneLineHint(AUTO_NAME_HINT) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                options.forEach { (option, label) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { kind = option }.fillMaxWidth(),
                    ) {
                        RadioButton(selected = kind == option, onClick = { kind = option })
                        Text(label, Modifier.padding(start = 4.dp))
                    }
                }
            }
        },
        confirmButton = {
            // Blank is fine: the container names itself from the titles inside (FEAT-37).
            TextButton(onClick = { onCreate(name.trim(), kind) }) {
                Text("Create")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * Full label editor for a container.
 */
@Composable
private fun ContainerLabelDialog(
    container: Container,
    onSave: (ContainerLabel?) -> Unit,
    onDismiss: () -> Unit,
) {
    val platform = LocalPlatform.current
    var selectedLogo by remember { mutableStateOf(container.label?.logo) }
    var textPosition by remember { mutableStateOf(container.label?.textPosition ?: ContainerLabelTextPosition.NONE) }
    var labelText by remember { mutableStateOf(container.label?.text ?: "") }
    var showInQr by remember { mutableStateOf(container.label?.showInQr ?: true) }

    val deepLink = "longbox://containers/${container.id.value}"

    @OptIn(ExperimentalResourceApi::class)
    val logoBytes by produceState<ByteArray?>(null, selectedLogo, showInQr) {
        value = if (selectedLogo != null && showInQr) {
            runCatching { Res.readBytes(logoResourcePath(selectedLogo!!)) }.getOrNull()
        } else {
            null
        }
    }
    val centerText = if (logoBytes != null && textPosition != ContainerLabelTextPosition.NONE && labelText.isNotEmpty()) labelText else null
    val textAbove = textPosition == ContainerLabelTextPosition.ABOVE
    val qr by produceState<ImageBitmap?>(null, deepLink, logoBytes, centerText, textAbove) {
        value = withContext(Dispatchers.Default) { platform.generateQrCode(deepLink, 512, logoBytes, centerText, textAbove) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Label — ${container.name}") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text("Style", style = MaterialTheme.typography.labelMedium)
                listOf(
                    ContainerLabelTextPosition.NONE to "Logo only",
                    ContainerLabelTextPosition.BELOW to "Logo + text below",
                    ContainerLabelTextPosition.ABOVE to "Logo + text above",
                ).forEach { (pos, label) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { textPosition = pos }.fillMaxWidth(),
                    ) {
                        RadioButton(selected = textPosition == pos, onClick = { textPosition = pos })
                        Text(label, Modifier.padding(start = 4.dp))
                    }
                }

                Text("Logo", style = MaterialTheme.typography.labelMedium)
                ContainerLabelLogo.entries.chunked(3).forEach { rowSlugs ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowSlugs.forEach { slug ->
                            val isSelected = selectedLogo == slug
                            Box(
                                Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .then(
                                        if (isSelected) {
                                            Modifier.border(
                                                2.dp,
                                                MaterialTheme.colorScheme.primary,
                                                RoundedCornerShape(8.dp),
                                            )
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .clickable { selectedLogo = slug },
                                contentAlignment = Alignment.Center,
                            ) {
                                Image(
                                    painter = painterResource(logoDrawableRes(slug)),
                                    contentDescription = slug.name,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.size(56.dp).padding(4.dp),
                                )
                            }
                        }
                    }
                }

                if (textPosition != ContainerLabelTextPosition.NONE) {
                    OutlinedTextField(
                        value = labelText,
                        onValueChange = { if (it.length <= 10) labelText = it },
                        label = { Text("Text (max 10 chars)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Text("Preview", style = MaterialTheme.typography.labelMedium)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    val logo = selectedLogo
                    if (logo != null) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            if (textPosition == ContainerLabelTextPosition.ABOVE && labelText.isNotEmpty()) {
                                Text(labelText, style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(4.dp))
                            }
                            Image(
                                painter = painterResource(logoDrawableRes(logo)),
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.size(64.dp),
                            )
                            if (textPosition == ContainerLabelTextPosition.BELOW && labelText.isNotEmpty()) {
                                Spacer(Modifier.height(4.dp))
                                Text(labelText, style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    } else {
                        Text(
                            "Select a logo above",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = showInQr, onCheckedChange = { showInQr = it })
                    Text("Include logo & text in QR label", Modifier.padding(start = 4.dp))
                }

                if (qr != null) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(
                            Modifier
                                .background(Color.White, RoundedCornerShape(4.dp))
                                .padding(8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                bitmap = qr!!,
                                contentDescription = "QR code for ${container.name}",
                                modifier = Modifier.size(180.dp),
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Scan to open this container in Longbox",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        platform.qrLabelOutput?.let { output ->
                            Spacer(Modifier.height(8.dp))
                            QrLabelOutputButton(
                                output = output,
                                fileName = qrLabelFileName(container.name),
                                render = { platform.generateQrCode(deepLink, QR_LABEL_OUTPUT_PX, logoBytes, centerText, textAbove) },
                            )
                        }
                    }
                } else if (!platform.supportsQrCode) {
                    Text(
                        "QR codes are not available on this platform.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val logo = selectedLogo
                    val label = if (logo != null) {
                        ContainerLabel(
                            logo = logo,
                            text = if (textPosition != ContainerLabelTextPosition.NONE) labelText else "",
                            textPosition = textPosition,
                            showInQr = showInQr,
                        )
                    } else {
                        null
                    }
                    onSave(label)
                },
            ) { Text("Save") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { onSave(null) }) { Text("Clear") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

private fun logoDrawableRes(slug: ContainerLabelLogo): DrawableResource = when (slug) {
    ContainerLabelLogo.DC -> Res.drawable.logo_dc
    ContainerLabelLogo.MARVEL -> Res.drawable.logo_marvel
    ContainerLabelLogo.BATMAN -> Res.drawable.logo_batman
    ContainerLabelLogo.CONAN -> Res.drawable.logo_conan
    ContainerLabelLogo.DYNAMITE -> Res.drawable.logo_dynamite
    ContainerLabelLogo.TITAN_BOOKS -> Res.drawable.logo_titan_books
}

private fun logoResourcePath(slug: ContainerLabelLogo): String = when (slug) {
    ContainerLabelLogo.DC -> "drawable/logo_dc.png"
    ContainerLabelLogo.MARVEL -> "drawable/logo_marvel.png"
    ContainerLabelLogo.BATMAN -> "drawable/logo_batman.png"
    ContainerLabelLogo.CONAN -> "drawable/logo_conan.png"
    ContainerLabelLogo.DYNAMITE -> "drawable/logo_dynamite.png"
    ContainerLabelLogo.TITAN_BOOKS -> "drawable/logo_titan_books.png"
}

/**
 * The New and Rename container dialogs' width: a name field's own width plus the dialog's 24dp padding each side.
 * Fixed, since left to size itself the dialog grows to fit the one-line hint at full size, which on desktop and
 * web made it far wider than its field (FIX-71); the hint shrinks to fit instead, as it already did on phones.
 */
internal val CONTAINER_NAME_DIALOG_WIDTH = TextFieldDefaults.MinWidth + 48.dp

internal const val CREATE_CONTAINER_DIALOG_TAG = "create-container-dialog"
internal const val RENAME_CONTAINER_DIALOG_TAG = "rename-container-dialog"

/** Under the name field: a container left unnamed is named from what's in it (FEAT-37). */
internal const val AUTO_NAME_HINT = "Leave blank to auto name after first and last titles inside."

/** Under the name field when the container already names itself, so its current name is in view. */
internal fun autoNamedHint(current: String) = "Auto named $current. Type a name to replace it."

/**
 * A name field's hint, kept to one line under the field: a size smaller than a usual hint, and smaller still
 * only if a narrow dialog needs it.
 */
@Composable
private fun OneLineHint(text: String) {
    val style = MaterialTheme.typography.labelSmall
    BasicText(
        text,
        style = style.copy(color = LocalContentColor.current),
        maxLines = 1,
        autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = style.fontSize, stepSize = 0.5.sp),
    )
}

/**
 * Renames [container]. One that names itself opens with the field empty and its current name in the hint,
 * so saving without typing keeps it naming itself; clearing a typed name makes it name itself again (FEAT-37).
 */
@Composable
internal fun RenameContainerDialog(
    container: Container,
    onRename: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(if (container.isAutoNamed) "" else container.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.width(CONTAINER_NAME_DIALOG_WIDTH).testTag(RENAME_CONTAINER_DIALOG_TAG),
        title = { Text("Rename container") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name") },
                supportingText = { OneLineHint(if (container.isAutoNamed) autoNamedHint(container.name) else AUTO_NAME_HINT) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onRename(name.trim()) }) {
                Text("Rename")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
