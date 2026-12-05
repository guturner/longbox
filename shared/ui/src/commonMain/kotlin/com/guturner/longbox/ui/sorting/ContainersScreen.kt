package com.guturner.longbox.ui.sorting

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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.labeling.constants.ContainerLabelLogo
import com.guturner.longbox.domain.labeling.constants.ContainerLabelTextPosition
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.logging.entities.AppLogger
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.presentation.sorting.views.ContainerViewModel
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.ThemeMode
import com.guturner.longbox.ui.collecting.AppSettingsDialog
import com.guturner.longbox.ui.collecting.LogViewerDialog
import com.guturner.longbox.ui.components.CoverSize
import com.guturner.longbox.ui.components.RainbowStripe
import com.guturner.longbox.ui.rainbowFor
import kotlinx.coroutines.Dispatchers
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

/** Number of pill columns per row. */
private const val COLS = 3

private val PILL_HEIGHT = 72.dp
private val PILL_CORNER = 14.dp
private val PILL_H_PAD = 8.dp
private val PILL_GAP = 6.dp
private val ROW_GAP = 6.dp

private data class DragInfo(
    val containerId: ContainerId,
    val startGlobalOffset: Offset,
    val currentGlobalOffset: Offset = startGlobalOffset,
)

/**
 * Returns the flat slot index of the nearest grid slot to [dropGlobal],
 * or null if the pointer is completely outside the tracked slots.
 */
private fun computeNearestSlot(
    dropGlobal: Offset,
    slotPositions: Map<Int, Rect>,
): Int? {
    if (slotPositions.isEmpty()) return null
    var best: Int? = null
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
 * Splits [slotMap] into rows of exactly [COLS] slots.
 * Slots beyond the end of [slotMap] in the last row are filled with null.
 */
private fun buildGridRows(
    slotMap: List<ContainerId?>,
    containersById: Map<ContainerId, Container>,
): List<List<Container?>> {
    if (slotMap.isEmpty()) return emptyList()
    val rows = mutableListOf<List<Container?>>()
    var i = 0
    while (i < slotMap.size) {
        rows.add((0 until COLS).map { col -> slotMap.getOrNull(i + col)?.let { containersById[it] } })
        i += COLS
    }
    return rows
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
    var dragInfo by remember { mutableStateOf<DragInfo?>(null) }
    // Key: flat slot index (rowIndex * COLS + colIndex)
    val slotPositions = remember { mutableStateMapOf<Int, Rect>() }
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
                    IconButton(onClick = { viewModel.refresh() }, enabled = !state.isLoading) {
                        if (state.isLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = MaterialTheme.colorScheme.onSurface)
                        }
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
                            DropdownMenuItem(
                                text = { Text("Help") },
                                onClick = {
                                    menuOpen = false
                                    onOpenHelp()
                                },
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Settings") },
                                onClick = {
                                    menuOpen = false
                                    showSettings = true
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
                    val rows = buildGridRows(state.slotMap, state.containersById)
                    // Always append a virtual empty row so the user can drag into a new row
                    val displayRows = rows + listOf(List(COLS) { null })
                    LazyColumn(
                        Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 4.dp),
                    ) {
                        displayRows.forEachIndexed { rowIdx, slots ->
                            item(key = "row-$rowIdx") {
                                GridRow(
                                    slots = slots,
                                    globalSlotOffset = rowIdx * COLS,
                                    rowColor = rainbowFor(rowIdx),
                                    draggingId = dragInfo?.containerId,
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

            // Ghost pill: snaps to the nearest grid slot during drag.
            dragInfo?.let { drag ->
                val nearest = computeNearestSlot(drag.currentGlobalOffset, slotPositions)
                val snapCenter = nearest
                    ?.let { slotPositions[it] }
                    ?.let { r -> Offset(r.left + r.width / 2f, r.top + r.height / 2f) }
                    ?: drag.currentGlobalOffset
                val localOffset = snapCenter - rootOffset
                Box(
                    Modifier
                        .offset {
                            IntOffset(
                                (localOffset.x - 80.dp.toPx()).toInt(),
                                (localOffset.y - (PILL_HEIGHT / 2).toPx()).toInt(),
                            )
                        }
                        .size(160.dp, PILL_HEIGHT)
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
            current = target.name,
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
        AppSettingsDialog(
            coverSize = coverSize,
            themeMode = themeMode,
            onCoverSizeChange = onCoverSizeChange,
            onThemeModeChange = onThemeModeChange,
            onDismiss = { showSettings = false },
        )
    }

    if (showLogs) {
        val logEntries by AppLogger.logEntryFlow.collectAsState()
        LogViewerDialog(entries = logEntries, onDismiss = { showLogs = false })
    }
}

/** One row in the pill grid. */
@Composable
private fun GridRow(
    slots: List<Container?>,
    globalSlotOffset: Int,
    rowColor: Color,
    draggingId: ContainerId?,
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
        Modifier
            .fillMaxWidth()
            .padding(horizontal = PILL_H_PAD, vertical = ROW_GAP / 2),
        horizontalArrangement = Arrangement.spacedBy(PILL_GAP),
    ) {
        slots.forEachIndexed { colIdx, container ->
            val flatIndex = globalSlotOffset + colIdx
            if (container != null) {
                ContainerPill(
                    container = container,
                    isDragging = draggingId == container.id,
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
                    modifier = Modifier.weight(1f),
                )
            } else {
                // Empty slot: invisible placeholder tracked for snap-to-grid.
                Box(
                    Modifier
                        .weight(1f)
                        .height(PILL_HEIGHT)
                        .onGloballyPositioned { coords ->
                            onSlotPositioned(flatIndex, coords.boundsInWindow())
                        },
                )
            }
        }
    }
}

/** Landscape pill card representing one container. */
@Composable
private fun ContainerPill(
    container: Container,
    isDragging: Boolean,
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
    var menuOpen by remember { mutableStateOf(false) }
    var pillGlobalPos by remember { mutableStateOf(Offset.Zero) }
    var dragAccum by remember { mutableStateOf(Offset.Zero) }

    Row(
        modifier = modifier
            .height(PILL_HEIGHT)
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
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.padding(start = 8.dp)) {
            Image(
                painter = painterResource(containerImageRes(container.kind, container.entryCount)),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(40.dp),
            )
            val logoSlug = container.label?.logo
            if (logoSlug != null) {
                Image(
                    painter = painterResource(logoDrawableRes(logoSlug)),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(18.dp)
                        .align(Alignment.BottomEnd)
                        .clip(CircleShape)
                        .background(Color.White)
                        .padding(2.dp),
                )
            }
        }
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            Text(
                container.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                kindLabel(container.kind),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.75f),
            )
        }
        Box {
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
internal fun CreateContainerDialog(
    onCreate: (String, ContainerKind) -> Unit,
    onDismiss: () -> Unit,
) {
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
    val qr by produceState<ImageBitmap?>(null, deepLink, logoBytes, labelText, textPosition) {
        val centerText = if (logoBytes != null && textPosition != ContainerLabelTextPosition.NONE && labelText.isNotEmpty()) labelText else null
        value = withContext(Dispatchers.Default) { platform.generateQrCode(deepLink, 512, logoBytes, centerText) }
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

@Composable
private fun RenameContainerDialog(
    current: String,
    onRename: (String) -> Unit,
    onDismiss: () -> Unit,
) {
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
