package com.guturner.longbox.ui.containers

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.ExperimentalResourceApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.guturner.longbox.domain.model.Container
import com.guturner.longbox.domain.model.ContainerId
import com.guturner.longbox.domain.model.ContainerKind
import com.guturner.longbox.domain.model.ContainerLabel
import com.guturner.longbox.domain.model.ContainerLogoSlug
import com.guturner.longbox.domain.model.LabelTextPosition
import com.guturner.longbox.domain.AppLogger
import com.guturner.longbox.presentation.ContainersViewModel
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.ThemeMode
import com.guturner.longbox.ui.components.CoverSize
import com.guturner.longbox.ui.components.RainbowStripe
import com.guturner.longbox.ui.library.AppSettingsDialog
import com.guturner.longbox.ui.library.LogViewerDialog
import com.guturner.longbox.ui.rainbowFor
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
import org.jetbrains.compose.resources.painterResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ContainersScreen(
    viewModel: ContainersViewModel,
    onFilterByContainer: (Container) -> Unit,
    coverSize: CoverSize,
    onCoverSizeChange: (CoverSize) -> Unit,
    onBrowseAll: () -> Unit = {},
    onOpenReleases: () -> Unit = {},
    onOpenPullList: () -> Unit = {},
    onOpenHelp: () -> Unit = {},
    onSignOut: () -> Unit = {},
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeModeChange: (ThemeMode) -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var showCreate by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<Container?>(null) }
    var labelTarget by remember { mutableStateOf<Container?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showLogs by remember { mutableStateOf(false) }
    val platform = LocalPlatform.current
    // Drag-and-drop state
    var dragInfo by remember { mutableStateOf<DragInfo?>(null) }
    // Key: (shelfIndex, slotIndex) — tracks all slots including empty ones for snap-to-grid.
    val slotPositions = remember { mutableStateMapOf<Pair<Int, Int>, Rect>() }
    var rootOffset by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it.text); viewModel.dismissMessage() }
    }

    Scaffold(
        topBar = {
            Column(Modifier.statusBarsPadding()) {
                // Logo header
                // On desktop, reserve space for the overlaid window control buttons (≈72 dp).
                val trailingReserve = if (platform.isCompactLayout) 0.dp else 72.dp
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp + trailingReserve, top = 12.dp, bottom = 12.dp),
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
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.Menu, contentDescription = "Menu", tint = MaterialTheme.colorScheme.onSurface)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(text = { Text("Show All Comics") }, onClick = { menuOpen = false; onBrowseAll() })
                            DropdownMenuItem(text = { Text("New Releases") }, onClick = { menuOpen = false; onOpenReleases() })
                            DropdownMenuItem(text = { Text("Pull List") }, onClick = { menuOpen = false; onOpenPullList() })
                            DropdownMenuItem(text = { Text("Help") }, onClick = { menuOpen = false; onOpenHelp() })
                            HorizontalDivider()
                            DropdownMenuItem(text = { Text("Settings") }, onClick = { menuOpen = false; showSettings = true })
                            DropdownMenuItem(text = { Text("Logs") }, onClick = { menuOpen = false; showLogs = true })
                            DropdownMenuItem(text = { Text("Sign Out") }, onClick = { menuOpen = false; onSignOut() })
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
                    val shelves = groupIntoShelves(state.containers, state.shelfBreaks)
                    val showDropZone = dragInfo != null
                    LazyColumn(
                        Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        shelves.forEachIndexed { shelfIndex, containersOnShelf ->
                            val globalOffset = shelves.take(shelfIndex).sumOf { it.size }
                            item(key = "shelf-$shelfIndex") {
                                ShelfRow(
                                    containers = containersOnShelf,
                                    shelfIndex = shelfIndex,
                                    globalOffset = globalOffset,
                                    totalCount = state.containers.size,
                                    shelfColor = rainbowFor(shelfIndex),
                                    draggingId = dragInfo?.containerId,
                                    onContainerClick = onFilterByContainer,
                                    onRename = { renameTarget = it },
                                    onLabel = { labelTarget = it },
                                    onDelete = { viewModel.deleteContainer(it.id) },
                                    onMoveUp = { viewModel.moveContainerUp(it) },
                                    onMoveDown = { viewModel.moveContainerDown(it) },
                                    onDragStart = { containerId, globalPos ->
                                        dragInfo = DragInfo(containerId, globalPos)
                                    },
                                    onDragUpdate = { globalPos ->
                                        dragInfo = dragInfo?.copy(currentGlobalOffset = globalPos)
                                    },
                                    onDragEnd = { _ ->
                                        val snappedSlot = computeNearestSlot(dragInfo!!.currentGlobalOffset, slotPositions)
                                        if (snappedSlot == null) {
                                            viewModel.moveContainerToNewShelf(dragInfo!!.containerId)
                                        } else {
                                            val (si, slotIdx) = snappedSlot
                                            val flatIndex = (shelves.take(si).sumOf { it.size } + slotIdx)
                                                .coerceIn(0, state.containers.lastIndex)
                                            viewModel.moveContainerToIndex(dragInfo!!.containerId, flatIndex)
                                        }
                                        dragInfo = null
                                    },
                                    onDragCancel = { dragInfo = null },
                                    onSlotPositioned = { slotIndex, rect ->
                                        slotPositions[Pair(shelfIndex, slotIndex)] = rect
                                    },
                                )
                            }
                        }
                        // Drop zone below the last shelf — drag here to create a new shelf
                        if (showDropZone) {
                            item(key = "drop-zone") {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(SHELF_TILE_HEIGHT + 24.dp)
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        "Drop here to create new shelf",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Ghost tile: snaps to the nearest grid slot during drag.
            dragInfo?.let { drag ->
                val nearestSlot = computeNearestSlot(drag.currentGlobalOffset, slotPositions)
                val snapCenter = nearestSlot
                    ?.let { slotPositions[it] }
                    ?.let { r -> Offset(r.left + r.width / 2f, r.top + r.height / 2f) }
                    ?: drag.currentGlobalOffset
                val localOffset = snapCenter - rootOffset
                Box(
                    Modifier
                        .offset { IntOffset(localOffset.x.toInt() - GHOST_HALF_WIDTH, localOffset.y.toInt() - GHOST_HALF_HEIGHT) }
                        .size(110.dp, SHELF_TILE_HEIGHT)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
                        .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)),
                )
            }
        }
    }

    if (showCreate) {
        CreateContainerDialog(
            onCreate = { name, kind -> viewModel.createContainer(name, kind); showCreate = false },
            onDismiss = { showCreate = false },
        )
    }

    renameTarget?.let { target ->
        RenameContainerDialog(
            current = target.name,
            onRename = { newName -> viewModel.renameContainer(target.id, newName); renameTarget = null },
            onDismiss = { renameTarget = null },
        )
    }

    labelTarget?.let { target ->
        ContainerLabelDialog(
            container = target,
            onSave = { label -> viewModel.updateLabel(target.id, label); labelTarget = null },
            onDismiss = { labelTarget = null },
        )
    }

    if (showSettings) {
        AppSettingsDialog(
            coverSize = coverSize,
            themeMode = themeMode,
            onCoverSizeChange = onCoverSizeChange,
            onThemeModeChange = onThemeModeChange,
            onDismiss = { showSettings = false },
        )
    }

    if (showLogs) {
        val logEntries by AppLogger.flow.collectAsState()
        LogViewerDialog(entries = logEntries, onDismiss = { showLogs = false })
    }
}

/** How many container tiles appear side-by-side on one shelf row (max before auto-wrapping). */
private const val CONTAINERS_PER_SHELF = 3
private val SHELF_TILE_HEIGHT = 160.dp

/**
 * Groups [containers] into shelf rows.
 * A new shelf starts whenever:
 *  - a container's ID is in [shelfBreaks] (user explicitly created a new shelf by dragging), or
 *  - the current shelf already has [CONTAINERS_PER_SHELF] items (automatic wrap).
 */
private fun groupIntoShelves(
    containers: List<Container>,
    shelfBreaks: Set<ContainerId>,
): List<List<Container>> {
    val result = mutableListOf<MutableList<Container>>()
    var current = mutableListOf<Container>()
    for (container in containers) {
        val startsNewShelf = current.isNotEmpty() &&
            (container.id in shelfBreaks || current.size >= CONTAINERS_PER_SHELF)
        if (startsNewShelf) {
            result.add(current)
            current = mutableListOf()
        }
        current.add(container)
    }
    if (current.isNotEmpty()) result.add(current)
    return result
}

private data class DragInfo(
    val containerId: ContainerId,
    val startGlobalOffset: Offset,
    val currentGlobalOffset: Offset = startGlobalOffset,
)

// Ghost tile offset from pointer (centres the ghost on the finger/cursor)
private const val GHOST_HALF_WIDTH = 55  // 110dp / 2
private const val GHOST_HALF_HEIGHT = 80 // 160dp / 2

/**
 * Returns the `(shelfIndex, slotIndex)` of the nearest grid slot to [dropGlobal],
 * or null if the pointer is below all slots (drop zone → new shelf).
 */
private fun computeNearestSlot(
    dropGlobal: Offset,
    slotPositions: Map<Pair<Int, Int>, Rect>,
): Pair<Int, Int>? {
    if (slotPositions.isEmpty()) return null
    val maxBottom = slotPositions.values.maxOfOrNull { it.bottom } ?: 0f
    if (dropGlobal.y > maxBottom) return null
    var best: Pair<Int, Int>? = null
    var bestDist = Float.MAX_VALUE
    for ((key, rect) in slotPositions) {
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

/**
 * One horizontal shelf row on the bookshelf home screen.
 * Each shelf has a rainbow colour background and independently scrolls left/right.
 */
@Composable
private fun ShelfRow(
    containers: List<Container>,
    shelfIndex: Int,
    globalOffset: Int,
    totalCount: Int,
    shelfColor: Color,
    draggingId: ContainerId?,
    onContainerClick: (Container) -> Unit,
    onRename: (Container) -> Unit,
    onLabel: (Container) -> Unit,
    onDelete: (Container) -> Unit,
    onMoveUp: (ContainerId) -> Unit,
    onMoveDown: (ContainerId) -> Unit,
    onDragStart: (ContainerId, Offset) -> Unit,
    onDragUpdate: (Offset) -> Unit,
    onDragEnd: (Offset) -> Unit,
    onDragCancel: () -> Unit,
    onSlotPositioned: (slotIndex: Int, rect: Rect) -> Unit,
) {
    Box(Modifier.fillMaxWidth().background(shelfColor)) {
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 16.dp)
                .height(SHELF_TILE_HEIGHT),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            repeat(CONTAINERS_PER_SHELF) { slotIndex ->
                val globalIndex = globalOffset + slotIndex
                val container = containers.getOrNull(slotIndex)
                if (container != null) {
                    ShelfContainerTile(
                        container = container,
                        isDragging = draggingId == container.id,
                        onClick = { onContainerClick(container) },
                        onRename = { onRename(container) },
                        onLabel = { onLabel(container) },
                        onDelete = { onDelete(container) },
                        onMoveUp = if (globalIndex > 0) { { onMoveUp(container.id) } } else null,
                        onMoveDown = if (globalIndex < totalCount - 1) { { onMoveDown(container.id) } } else null,
                        onDragStart = { globalPos -> onDragStart(container.id, globalPos) },
                        onDragUpdate = onDragUpdate,
                        onDragEnd = onDragEnd,
                        onDragCancel = onDragCancel,
                        onPositioned = { rect -> onSlotPositioned(slotIndex, rect) },
                    )
                } else {
                    // Empty slot: invisible placeholder; still tracked for snap-to-grid.
                    Box(
                        Modifier
                            .width(110.dp)
                            .fillMaxHeight()
                            .onGloballyPositioned { coords ->
                                onSlotPositioned(slotIndex, coords.boundsInWindow())
                            },
                    )
                }
            }
        }
        // "Shelf board" — a dark strip at the bottom to give a physical shelf feel.
        HorizontalDivider(
            Modifier.align(Alignment.BottomStart),
            thickness = 8.dp,
            color = Color.Black.copy(alpha = 0.25f),
        )
    }
}

/** Portrait container tile that sits on a shelf row. */
@Composable
private fun ShelfContainerTile(
    container: Container,
    isDragging: Boolean,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onLabel: () -> Unit,
    onDelete: () -> Unit,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
    onDragStart: (Offset) -> Unit,
    onDragUpdate: (Offset) -> Unit,
    onDragEnd: (Offset) -> Unit,
    onDragCancel: () -> Unit,
    onPositioned: (Rect) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    var tileGlobalPos by remember { mutableStateOf(Offset.Zero) }
    var dragAccum by remember { mutableStateOf(Offset.Zero) }

    Box(
        Modifier
            .width(110.dp)
            .fillMaxHeight()
            .onGloballyPositioned { coords ->
                val bounds = coords.boundsInWindow()
                tileGlobalPos = bounds.topLeft
                onPositioned(bounds)
            }
            .pointerInput(container.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { localOffset ->
                        dragAccum = Offset.Zero
                        onDragStart(tileGlobalPos + localOffset)
                    },
                    onDrag = { _, amount ->
                        dragAccum += amount
                        onDragUpdate(tileGlobalPos + dragAccum)
                    },
                    onDragEnd = {
                        onDragEnd(tileGlobalPos + dragAccum)
                        dragAccum = Offset.Zero
                    },
                    onDragCancel = {
                        onDragCancel()
                        dragAccum = Offset.Zero
                    },
                )
            },
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .clickable(onClick = onClick)
                .padding(4.dp)
                .then(if (isDragging) Modifier.background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(8.dp)) else Modifier),
        ) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Image(
                    painter = painterResource(containerImageRes(container.kind, container.entryCount)),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
                container.label?.logoSlug?.let { slug ->
                    Image(
                        painter = painterResource(logoDrawableRes(slug)),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(24.dp)
                            .align(Alignment.BottomEnd)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color.White.copy(alpha = 0.9f)),
                    )
                }
            }
            Text(
                container.name,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            )
            val capacity = container.kind.capacity()
            val isFull = capacity != null && container.entryCount >= capacity
            Text(
                if (isFull) "Full" else "${container.entryCount}",
                style = MaterialTheme.typography.labelSmall,
                color = if (isFull) MaterialTheme.colorScheme.error else Color.White.copy(alpha = 0.7f),
            )
        }
        // Options button in top-right corner
        Box(Modifier.align(Alignment.TopEnd)) {
            IconButton(
                onClick = { menuOpen = true },
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    Icons.Filled.MoreVert,
                    contentDescription = "Options",
                    tint = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.size(16.dp),
                )
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                if (onMoveUp != null) {
                    DropdownMenuItem(text = { Text("Move left") }, onClick = { menuOpen = false; onMoveUp() })
                }
                if (onMoveDown != null) {
                    DropdownMenuItem(text = { Text("Move right") }, onClick = { menuOpen = false; onMoveDown() })
                }
                DropdownMenuItem(text = { Text("Rename") }, onClick = { menuOpen = false; onRename() })
                DropdownMenuItem(text = { Text("Label") }, onClick = { menuOpen = false; onLabel() })
                DropdownMenuItem(text = { Text("Remove") }, onClick = { menuOpen = false; onDelete() })
            }
        }
    }
}

/** Maximum comic capacity; null = unlimited (STACK). */
private fun ContainerKind.capacity() = when (this) {
    ContainerKind.STACK -> null
    ContainerKind.SHORT_BOX -> 100
    ContainerKind.LONG_BOX -> 250
}

private fun containerImageRes(kind: ContainerKind, entryCount: Int) = when (kind) {
    ContainerKind.STACK -> when {
        entryCount >= 25 -> Res.drawable.container_stack_tall
        entryCount >= 10 -> Res.drawable.container_stack_medium
        else -> Res.drawable.container_stack_short
    }
    ContainerKind.SHORT_BOX -> when {
        entryCount == 0 -> Res.drawable.container_shortbox_empty
        entryCount.toFloat() / 100f >= 0.75f -> Res.drawable.container_shortbox_full
        else -> Res.drawable.container_shortbox_half
    }
    ContainerKind.LONG_BOX -> when {
        entryCount.toFloat() / 250f >= 0.75f -> Res.drawable.container_longbox_full
        entryCount.toFloat() / 250f >= 0.25f -> Res.drawable.container_longbox_half
        else -> Res.drawable.container_longbox_empty
    }
}

private fun kindLabel(kind: ContainerKind) = when (kind) {
    ContainerKind.STACK -> "Stack"
    ContainerKind.SHORT_BOX -> "Short Box"
    ContainerKind.LONG_BOX -> "Long Box"
}

@Composable
internal fun CreateContainerDialog(onCreate: (String, ContainerKind) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(ContainerKind.SHORT_BOX) }

    val options = listOf(
        ContainerKind.STACK to "Stack",
        ContainerKind.SHORT_BOX to "Short Box (~100 comics)",
        ContainerKind.LONG_BOX to "Long Box (~250 comics)",
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New container") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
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
            TextButton(onClick = { if (name.isNotBlank()) onCreate(name, kind) }, enabled = name.isNotBlank()) {
                Text("Create")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * Full label editor for a container.
 * Allows choosing a logo, style (logo only / logo+text above / below), text (≤10 chars),
 * and whether the logo/text should be overlaid on the QR code.
 */
@Composable
private fun ContainerLabelDialog(
    container: Container,
    onSave: (ContainerLabel?) -> Unit,
    onDismiss: () -> Unit,
) {
    val platform = LocalPlatform.current
    var selectedLogo by remember { mutableStateOf(container.label?.logoSlug) }
    var textPosition by remember { mutableStateOf(container.label?.textPosition ?: LabelTextPosition.NONE) }
    var labelText by remember { mutableStateOf(container.label?.text ?: "") }
    var showInQr by remember { mutableStateOf(container.label?.showInQr ?: true) }

    val deepLink = "longbox://containers/${container.id.value}"
    @OptIn(ExperimentalResourceApi::class)
    val logoBytes by produceState<ByteArray?>(null, selectedLogo, showInQr) {
        value = if (selectedLogo != null && showInQr) {
            runCatching { Res.readBytes(logoResourcePath(selectedLogo!!)) }.getOrNull()
        } else null
    }
    val qr by produceState<ImageBitmap?>(null, deepLink, logoBytes) {
        value = withContext(Dispatchers.Default) { platform.generateQrCode(deepLink, 512, logoBytes) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Label — ${container.name}") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                // ── Style ──────────────────────────────────────────────
                Text("Style", style = MaterialTheme.typography.labelMedium)
                listOf(
                    LabelTextPosition.NONE to "Logo only",
                    LabelTextPosition.BELOW to "Logo + text below",
                    LabelTextPosition.ABOVE to "Logo + text above",
                ).forEach { (pos, label) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { textPosition = pos }.fillMaxWidth(),
                    ) {
                        RadioButton(selected = textPosition == pos, onClick = { textPosition = pos })
                        Text(label, Modifier.padding(start = 4.dp))
                    }
                }

                // ── Logo picker ────────────────────────────────────────
                Text("Logo", style = MaterialTheme.typography.labelMedium)
                ContainerLogoSlug.entries.chunked(3).forEach { rowSlugs ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowSlugs.forEach { slug ->
                            val isSelected = selectedLogo == slug
                            Box(
                                Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .then(
                                        if (isSelected) Modifier.border(
                                            2.dp,
                                            MaterialTheme.colorScheme.primary,
                                            RoundedCornerShape(8.dp),
                                        ) else Modifier,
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

                // ── Text field (shown for text modes) ──────────────────
                if (textPosition != LabelTextPosition.NONE) {
                    OutlinedTextField(
                        value = labelText,
                        onValueChange = { if (it.length <= 10) labelText = it },
                        label = { Text("Text (max 10 chars)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // ── Live preview ───────────────────────────────────────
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
                            if (textPosition == LabelTextPosition.ABOVE && labelText.isNotEmpty()) {
                                Text(labelText, style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(4.dp))
                            }
                            Image(
                                painter = painterResource(logoDrawableRes(logo)),
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.size(64.dp),
                            )
                            if (textPosition == LabelTextPosition.BELOW && labelText.isNotEmpty()) {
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

                // ── QR Code inclusion toggle ───────────────────────────
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = showInQr, onCheckedChange = { showInQr = it })
                    Text("Include logo & text in QR label", Modifier.padding(start = 4.dp))
                }

                // ── QR Code display ────────────────────────────────────
                // The logo (if enabled) is composited into the bitmap at Level-H error correction,
                // not overlaid in Compose, so the QR data modules remain readable.
                if (qr != null) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        // Sticker preview: QR + label text inside a white rounded box
                        Box(
                            Modifier
                                .background(Color.White, RoundedCornerShape(4.dp))
                                .padding(8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                if (showInQr && selectedLogo != null &&
                                    textPosition == LabelTextPosition.ABOVE && labelText.isNotEmpty()
                                ) {
                                    Text(labelText, style = MaterialTheme.typography.labelSmall, color = Color.Black)
                                    Spacer(Modifier.height(4.dp))
                                }
                                Image(
                                    bitmap = qr!!,
                                    contentDescription = "QR code for ${container.name}",
                                    modifier = Modifier.size(180.dp),
                                )
                                if (showInQr && selectedLogo != null &&
                                    textPosition == LabelTextPosition.BELOW && labelText.isNotEmpty()
                                ) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(labelText, style = MaterialTheme.typography.labelSmall, color = Color.Black)
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Scan to open this container in Longbox",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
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
                            logoSlug = logo,
                            text = if (textPosition != LabelTextPosition.NONE) labelText else "",
                            textPosition = textPosition,
                            showInQr = showInQr,
                        )
                    } else null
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

private fun logoDrawableRes(slug: ContainerLogoSlug): DrawableResource = when (slug) {
    ContainerLogoSlug.DC -> Res.drawable.logo_dc
    ContainerLogoSlug.MARVEL -> Res.drawable.logo_marvel
    ContainerLogoSlug.BATMAN -> Res.drawable.logo_batman
    ContainerLogoSlug.CONAN -> Res.drawable.logo_conan
    ContainerLogoSlug.DYNAMITE -> Res.drawable.logo_dynamite
    ContainerLogoSlug.TITAN_BOOKS -> Res.drawable.logo_titan_books
}

/** Returns the composeResources-relative path for use with [Res.readBytes]. */
private fun logoResourcePath(slug: ContainerLogoSlug): String = when (slug) {
    ContainerLogoSlug.DC -> "drawable/logo_dc.png"
    ContainerLogoSlug.MARVEL -> "drawable/logo_marvel.png"
    ContainerLogoSlug.BATMAN -> "drawable/logo_batman.png"
    ContainerLogoSlug.CONAN -> "drawable/logo_conan.png"
    ContainerLogoSlug.DYNAMITE -> "drawable/logo_dynamite.png"
    ContainerLogoSlug.TITAN_BOOKS -> "drawable/logo_titan_books.png"
}

@Composable
private fun RenameContainerDialog(current: String, onRename: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename container") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name") },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = { if (name.isNotBlank()) onRename(name) }, enabled = name.isNotBlank()) {
                Text("Rename")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
