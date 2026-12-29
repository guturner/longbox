package com.guturner.longbox.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.marketplace.views.PreferredSellersViewModel
import com.guturner.longbox.ui.ThemeMode
import com.guturner.longbox.ui.components.CoverSize
import com.guturner.longbox.ui.rainbowFor
import com.guturner.longbox.ui.session.ServerChoice

/**
 * App-wide settings (FEAT-13), each in a section that opens and closes: cover size, marketplace (FEAT-42), theme,
 * debug tools (#155) and what this app is (#234).
 */
@Composable
internal fun AppSettingsDialog(
    coverSize: CoverSize,
    themeMode: ThemeMode,
    onCoverSizeChange: (CoverSize) -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onDismiss: () -> Unit,
    /** The account's preferred eBay sellers; null leaves the Marketplace section out. */
    preferredSellers: PreferredSellersViewModel? = null,
    /** Null leaves the Debug Tools section out. */
    debugTools: DebugTools? = null,
    /** Null leaves the Server section out: the web app belongs to the server it came from (FIX-103). */
    server: ServerChoice? = null,
) {
    var open by remember { mutableStateOf<SettingsSection?>(null) }
    val toggle: (SettingsSection) -> Unit = { section -> open = if (open == section) null else section }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings") },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Section(SettingsSection.COVER_SIZE, open == SettingsSection.COVER_SIZE, toggle) {
                    CoverSize.entries.forEach { size ->
                        Choice(size.label, selected = coverSize == size) { onCoverSizeChange(size) }
                    }
                }
                if (preferredSellers != null) {
                    HorizontalDivider()
                    Section(SettingsSection.MARKETPLACE, open == SettingsSection.MARKETPLACE, toggle) {
                        PreferredSellers(preferredSellers)
                    }
                }
                HorizontalDivider()
                Section(SettingsSection.THEME, open == SettingsSection.THEME, toggle) {
                    ThemeMode.entries.forEach { mode ->
                        Choice(mode.label, selected = themeMode == mode) { onThemeModeChange(mode) }
                    }
                }
                if (server != null) {
                    HorizontalDivider()
                    Section(SettingsSection.SERVER, open == SettingsSection.SERVER, toggle) {
                        Text(server.address, style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = server.onChange) { Text("Change server") }
                    }
                }
                if (debugTools != null) {
                    HorizontalDivider()
                    Section(SettingsSection.DEBUG_TOOLS, open == SettingsSection.DEBUG_TOOLS, toggle) {
                        DebugToolButtons(debugTools)
                    }
                }
                HorizontalDivider()
                Section(SettingsSection.ABOUT, open == SettingsSection.ABOUT, toggle) { About() }
            }
        },
    )
}

internal enum class SettingsSection(val title: String) {
    COVER_SIZE("Cover Size"),
    MARKETPLACE("Marketplace"),
    THEME("Theme"),
    SERVER("Server"),
    DEBUG_TOOLS("Debug Tools"),
    ABOUT("About"),
}

/** A heading that opens and closes its section; opening one closes the others. */
@Composable
private fun Section(
    section: SettingsSection,
    expanded: Boolean,
    onToggle: (SettingsSection) -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = if (expanded) "Collapse" else "Expand") { onToggle(section) }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(section.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
    }
    AnimatedVisibility(expanded) {
        Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
    }
}

@Composable
private fun Choice(
    label: String,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onSelect), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onSelect)
        Text(label, Modifier.padding(start = 4.dp))
    }
}

@Composable
private fun PreferredSellers(viewModel: PreferredSellersViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Text("Preferred eBay sellers", style = MaterialTheme.typography.labelLarge)
    Text(
        "Searching for a Pull List issue on eBay will prioritize these sellers in this order. Drag the handle on the left to reorder.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    when (val sellers = state.sellers) {
        Loadable.Loading -> Text("Loading…")

        is Loadable.Failed -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text(sellers.message.text, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
            TextButton(onClick = viewModel::load) { Text("Retry") }
        }

        is Loadable.Ready -> {
            SellerRows(sellers.value, onMove = viewModel::move, onDrop = viewModel::finishMove, onRemove = viewModel::remove)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = state.draft,
                    onValueChange = viewModel::setDraft,
                    singleLine = true,
                    enabled = !state.isFull,
                    label = { Text("eBay username") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { viewModel.add() }),
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = viewModel::add, enabled = !state.isFull && state.draft.isNotBlank()) { Text("Add") }
            }
        }
    }
    state.message?.let { Text(it.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
}

/**
 * The sellers in priority order, each a pill in the shelf's rainbow by position (first is red, as the top shelf
 * is). Dragging a row's handle moves it past its neighbours as it goes half a row up or down; letting go saves
 * the order once.
 */
@Composable
private fun SellerRows(
    sellers: List<String>,
    onMove: (from: Int, to: Int) -> Unit,
    onDrop: () -> Unit,
    onRemove: (String) -> Unit,
) {
    var dragging by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    val rowHeight = with(LocalDensity.current) { (SELLER_ROW_HEIGHT + SELLER_ROW_GAP).dp.toPx() }
    val currentSellers by rememberUpdatedState(sellers)

    Column(verticalArrangement = Arrangement.spacedBy(SELLER_ROW_GAP.dp)) {
        sellers.forEachIndexed { index, seller ->
            key(seller) {
                val isDragging = dragging == seller
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(SELLER_ROW_HEIGHT.dp)
                        .zIndex(if (isDragging) 1f else 0f)
                        .graphicsLayer { translationY = if (isDragging) offset else 0f }
                        .clip(RoundedCornerShape(SELLER_ROW_CORNER.dp))
                        .background(rainbowFor(index).copy(alpha = if (isDragging) DRAGGING_ALPHA else 1f)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Filled.DragHandle,
                        contentDescription = "Drag to reorder $seller",
                        tint = Color.White,
                        modifier = Modifier.padding(horizontal = 4.dp).pointerInput(seller) {
                            detectDragGestures(
                                onDragStart = {
                                    dragging = seller
                                    offset = 0f
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    offset += amount.y
                                    val at = currentSellers.indexOf(seller)
                                    if (offset > rowHeight / 2 && at < currentSellers.lastIndex) {
                                        onMove(at, at + 1)
                                        offset -= rowHeight
                                    } else if (offset < -rowHeight / 2 && at > 0) {
                                        onMove(at, at - 1)
                                        offset += rowHeight
                                    }
                                },
                                onDragEnd = {
                                    dragging = null
                                    offset = 0f
                                    onDrop()
                                },
                                onDragCancel = {
                                    dragging = null
                                    offset = 0f
                                    onDrop()
                                },
                            )
                        },
                    )
                    Text("${index + 1}. $seller", color = Color.White, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    IconButton(onClick = { onRemove(seller) }) {
                        Icon(Icons.Filled.Close, contentDescription = "Remove $seller", tint = Color.White)
                    }
                }
            }
        }
    }
}

private const val SELLER_ROW_HEIGHT = 48
private const val SELLER_ROW_GAP = 4
private const val SELLER_ROW_CORNER = 14

/** How see-through a row is while dragged, as a dragged shelf container is. */
private const val DRAGGING_ALPHA = 0.4f
