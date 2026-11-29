package com.guturner.longbox.ui.containers

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.guturner.longbox.domain.model.Container
import com.guturner.longbox.domain.model.ContainerId
import com.guturner.longbox.domain.model.ContainerKind
import com.guturner.longbox.domain.model.ContainerLabel
import com.guturner.longbox.domain.model.ContainerLogoSlug
import com.guturner.longbox.domain.model.LabelTextPosition
import com.guturner.longbox.presentation.ContainersViewModel
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.components.RainbowStripe
import com.guturner.longbox.ui.rainbowFor
import longbox.shared.ui.generated.resources.Res
import longbox.shared.ui.generated.resources.container_longbox_empty
import longbox.shared.ui.generated.resources.container_longbox_full
import longbox.shared.ui.generated.resources.container_shortbox_empty
import longbox.shared.ui.generated.resources.container_shortbox_full
import longbox.shared.ui.generated.resources.container_stack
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
fun ContainersScreen(
    viewModel: ContainersViewModel,
    onFilterByContainer: (Container) -> Unit,
    onBrowseAll: () -> Unit = {},
    onOpenPullList: () -> Unit = {},
    onOpenHelp: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var showCreate by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<Container?>(null) }
    var labelTarget by remember { mutableStateOf<Container?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    val platform = LocalPlatform.current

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
                            DropdownMenuItem(text = { Text("Browse all comics") }, onClick = { menuOpen = false; onBrowseAll() })
                            DropdownMenuItem(text = { Text("Pull List") }, onClick = { menuOpen = false; onOpenPullList() })
                            DropdownMenuItem(text = { Text("Help") }, onClick = { menuOpen = false; onOpenHelp() })
                            platform.onOpenSettings?.let { openSettings ->
                                HorizontalDivider()
                                DropdownMenuItem(text = { Text("Settings…") }, onClick = { menuOpen = false; openSettings() })
                            }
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
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.containers.isEmpty() && !state.isLoading) {
                Column(
                    Modifier.weight(1f).padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "No stacks or boxes yet.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        "Tap + to create your first container.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    itemsIndexed(state.containers, key = { _, c -> c.id.value }) { index, container ->
                        ContainerTile(
                            container = container,
                            tileColor = rainbowFor(index),
                            onClick = { onFilterByContainer(container) },
                            onRename = { renameTarget = container },
                            onLabel = { labelTarget = container },
                            onDelete = { viewModel.deleteContainer(container.id) },
                            onMoveUp = if (index > 0) { { viewModel.moveContainerUp(container.id) } } else null,
                            onMoveDown = if (index < state.containers.lastIndex) { { viewModel.moveContainerDown(container.id) } } else null,
                        )
                    }
                }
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
}

@Composable
private fun ContainerTile(
    container: Container,
    tileColor: Color,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onLabel: () -> Unit,
    onDelete: () -> Unit,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
) {
    Surface(
        onClick = onClick,
        color = tileColor,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(
            Modifier.height(80.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(80.dp)) {
                Image(
                    painter = painterResource(containerImageRes(container.kind, container.entryCount)),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(8.dp),
                )
                container.label?.logoSlug?.let { slug ->
                    Image(
                        painter = painterResource(logoDrawableRes(slug)),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(28.dp)
                            .align(Alignment.BottomEnd)
                            .padding(2.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color.White.copy(alpha = 0.9f)),
                    )
                }
            }
            val capacity = container.kind.capacity()
            val isFull = capacity != null && container.entryCount >= capacity
            Column(
                Modifier.weight(1f).padding(start = 8.dp, end = 8.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    container.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Text(
                    kindLabel(container.kind),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.8f),
                )
                if (capacity != null) {
                    val fill = (container.entryCount.toFloat() / capacity).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { fill },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        color = if (isFull) MaterialTheme.colorScheme.error else Color.White.copy(alpha = 0.85f),
                        trackColor = Color.White.copy(alpha = 0.3f),
                    )
                }
            }
            Badge(
                containerColor = if (isFull) MaterialTheme.colorScheme.error else Color.White.copy(alpha = 0.25f),
                contentColor = Color.White,
                modifier = Modifier.padding(end = 8.dp),
            ) { Text(if (isFull) "Full" else "${container.entryCount}") }
            val platform = LocalPlatform.current
            // Up / Down reorder arrows (shown on both platforms)
            Column {
                IconButton(
                    onClick = { onMoveUp?.invoke() },
                    enabled = onMoveUp != null,
                ) {
                    Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Move up", tint = Color.White.copy(alpha = if (onMoveUp != null) 0.9f else 0.3f))
                }
                IconButton(
                    onClick = { onMoveDown?.invoke() },
                    enabled = onMoveDown != null,
                ) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Move down", tint = Color.White.copy(alpha = if (onMoveDown != null) 0.9f else 0.3f))
                }
            }
            if (platform.isCompactLayout) {
                // On Android: collapse actions into a single ellipsis dropdown to save space.
                var tileMenuOpen by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { tileMenuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Options", tint = Color.White)
                    }
                    DropdownMenu(expanded = tileMenuOpen, onDismissRequest = { tileMenuOpen = false }) {
                        DropdownMenuItem(text = { Text("Rename") }, onClick = { tileMenuOpen = false; onRename() })
                        DropdownMenuItem(text = { Text("Label") }, onClick = { tileMenuOpen = false; onLabel() })
                        DropdownMenuItem(text = { Text("Remove") }, onClick = { tileMenuOpen = false; onDelete() })
                    }
                }
            } else {
                // On Desktop/Web: keep actions expanded for easy mouse access.
                TextButton(onClick = onRename) {
                    Text("Rename", color = Color.White.copy(alpha = 0.85f))
                }
                TextButton(onClick = onLabel) {
                    Text("Label", color = Color.White.copy(alpha = 0.85f))
                }
                TextButton(onClick = onDelete) {
                    Text("Remove", color = Color.White.copy(alpha = 0.85f))
                }
            }
            Spacer(Modifier.width(4.dp))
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
    ContainerKind.STACK -> Res.drawable.container_stack
    ContainerKind.SHORT_BOX -> if (entryCount == 0) Res.drawable.container_shortbox_empty else Res.drawable.container_shortbox_full
    ContainerKind.LONG_BOX -> if (entryCount == 0) Res.drawable.container_longbox_empty else Res.drawable.container_longbox_full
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
                        if (showInQr && selectedLogo != null &&
                            textPosition == LabelTextPosition.ABOVE && labelText.isNotEmpty()
                        ) {
                            Text(labelText, style = MaterialTheme.typography.labelSmall)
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
                            Text(labelText, style = MaterialTheme.typography.labelSmall)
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
