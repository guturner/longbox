package com.guturner.longbox.ui.tagging

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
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
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.presentation.tagging.states.UserStoryArcRow
import com.guturner.longbox.presentation.tagging.views.StoryArcBuilderViewModel
import com.guturner.longbox.presentation.tagging.views.UserStoryArcsViewModel
import com.guturner.longbox.ui.components.BackAndHomeButtons
import com.guturner.longbox.ui.components.CenteredMessage
import com.guturner.longbox.ui.components.MetronAttribution
import com.guturner.longbox.ui.components.RainbowStripe

/**
 * "Story Arcs" (FEAT-33; Show All Comics menu only since FIX-74): the user's list of arcs, the same on every device. Tap an arc
 * to see its comics; add catalog arcs or your own with the builder, and edit or remove them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StoryArcsScreen(
    viewModel: UserStoryArcsViewModel,
    builderViewModel: StoryArcBuilderViewModel,
    onBack: () -> Unit,
    onGoHome: () -> Unit,
    onOpenArc: (UserStoryArc) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val builderState by builderViewModel.state.collectAsStateWithLifecycle()
    var building by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<UserStoryArc?>(null) }
    var sorting by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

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
                    title = { Text("Story arcs") },
                    navigationIcon = { BackAndHomeButtons(onBack, onGoHome) },
                    actions = {
                        // The order is the account's, saved for every device (FIX-98).
                        IconButton(onClick = { sorting = true }) {
                            Icon(Icons.Filled.Sort, contentDescription = "Sort")
                        }
                    },
                )
                RainbowStripe()
                if (state.isLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    builderViewModel.start()
                    building = true
                },
            ) { Icon(Icons.Filled.Add, contentDescription = "Add an arc") }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.rows.isEmpty() && !state.isLoading) {
                CenteredMessage(
                    "No arcs yet.\nTap + to add a story arc or event from the catalog, or make your own and attach it to your comics.",
                    Modifier.weight(1f),
                )
            } else {
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 4.dp)) {
                    items(state.rows, key = { it.arc.id.value }) { row ->
                        ArcRow(
                            row,
                            onOpen = { onOpenArc(row.arc) },
                            onEdit = {
                                builderViewModel.startEditing(row.arc)
                                building = true
                            },
                            onRemove = { removing = row.arc },
                        )
                        HorizontalDivider()
                    }
                }
            }
            MetronAttribution(Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        }
    }

    if (building) StoryArcBuilderDialog(builderState, builderViewModel) { building = false }

    if (sorting) {
        StoryArcSortDialog(
            current = state.sort,
            onApply = { sort ->
                viewModel.sortBy(sort)
                sorting = false
            },
            onDismiss = { sorting = false },
        )
    }

    removing?.let { arc ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${arc.displayName}?") },
            text = {
                val comesBack = if (arc.catalogId != null) " Comics in it won't add it back; add it again from the catalog to undo." else ""
                Text("It comes off your arcs list and off every comic you attached it to, on all your devices. Your comics stay.$comesBack")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.delete(arc)
                        removing = null
                    },
                ) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ArcRow(
    row: UserStoryArcRow,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ArcDot(row.arc.color, 14.dp)
        Column(Modifier.weight(1f)) {
            Text(row.arc.displayName, style = MaterialTheme.typography.bodyLarge)
            // With an alias, the arc's own name still shows, so it can be found in the catalog (FEAT-46).
            if (row.arc.alias != null) Text(row.arc.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            row.arc.description?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                (row.arc.catalogId?.let { "${it.source.displayName} arc" } ?: "Your arc") + " · " +
                    if (row.comicCount == 1) "1 comic" else "${row.comicCount} comics",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box {
            IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Options for ${row.arc.displayName}") }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("Edit") },
                    onClick = {
                        menuOpen = false
                        onEdit()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Remove") },
                    onClick = {
                        menuOpen = false
                        onRemove()
                    },
                )
            }
        }
    }
}
