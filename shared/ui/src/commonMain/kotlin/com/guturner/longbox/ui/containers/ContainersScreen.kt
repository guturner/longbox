package com.guturner.longbox.ui.containers

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.guturner.longbox.domain.model.Container
import com.guturner.longbox.domain.model.ContainerId
import com.guturner.longbox.domain.model.ContainerKind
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
import longbox.shared.ui.generated.resources.longbox_logo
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
        ContainerLabelDialog(container = target, onDismiss = { labelTarget = null })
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
            Image(
                painter = painterResource(containerImageRes(container.kind, container.entryCount)),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(80.dp).padding(8.dp),
            )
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

/** Shows a printable QR code label for [container]. The QR encodes a deep-link URL the user can
 *  scan to open the container directly in Longbox on another device or after a cold reinstall. */
@Composable
private fun ContainerLabelDialog(container: Container, onDismiss: () -> Unit) {
    val platform = LocalPlatform.current
    val deepLink = "longbox://containers/${container.id.value}"
    val qr: ImageBitmap? = remember(deepLink) { platform.generateQrCode(deepLink, 512) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(container.name) },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (qr != null) {
                    Image(
                        bitmap = qr,
                        contentDescription = "QR code for ${container.name}",
                        modifier = Modifier.size(220.dp),
                    )
                } else {
                    Text(
                        "QR codes are not available on this platform.\nUse the app to navigate to this container.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "${kindLabel(container.kind)} · ${container.entryCount} comics",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "Scan to open this container in Longbox",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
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
