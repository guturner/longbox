package com.guturner.longbox.ui.pulling

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.SeriesExclusion
import com.guturner.longbox.ui.components.CenteredMessage

private enum class EditorView(val label: String) {
    PULLS("Pulls"),
    EXCLUSIONS("Exclusions"),
}

/**
 * Full-screen view of the pull list, switched between what's pulled (remove entries, or add one with
 * the + in the corner) and which titles are left out of followed publishers (include them again).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PullListEditor(
    entries: List<PullListEntry>,
    onAdd: () -> Unit,
    onRemove: (PullListEntry) -> Unit,
    onIncludeAgain: (PullListEntry.ByPublisher, SeriesExclusion) -> Unit,
    onClose: () -> Unit,
) {
    var view by remember { mutableStateOf(EditorView.PULLS) }
    val exclusions = entries.filterIsInstance<PullListEntry.ByPublisher>().flatMap { entry -> entry.excludedSeries.map { entry to it } }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = { Text("Edit pull list") },
                        navigationIcon = {
                            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close") }
                        },
                    )
                },
                floatingActionButton = {
                    if (view == EditorView.PULLS) {
                        FloatingActionButton(onClick = onAdd) {
                            Icon(Icons.Filled.Add, contentDescription = "Add to pull list")
                        }
                    }
                },
            ) { padding ->
                Column(Modifier.fillMaxSize().padding(padding)) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        EditorView.entries.forEachIndexed { index, option ->
                            SegmentedButton(
                                selected = view == option,
                                onClick = { view = option },
                                shape = SegmentedButtonDefaults.itemShape(index, EditorView.entries.size),
                            ) { Text(option.label) }
                        }
                    }
                    when (view) {
                        EditorView.PULLS -> PullsList(entries, onRemove)
                        EditorView.EXCLUSIONS -> ExclusionsList(exclusions, onIncludeAgain)
                    }
                }
            }
        }
    }
}

@Composable
private fun PullsList(
    entries: List<PullListEntry>,
    onRemove: (PullListEntry) -> Unit,
) {
    if (entries.isEmpty()) {
        CenteredMessage("Nothing on your pull list yet.\nTap + to add a publisher or a title.", Modifier.fillMaxSize())
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(entries, key = { it.toString() }) { entry ->
            EditorRow(entry.displayName, supporting = null) {
                IconButton(onClick = { onRemove(entry) }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Remove ${entry.displayName}")
                }
            }
        }
    }
}

@Composable
private fun ExclusionsList(
    exclusions: List<Pair<PullListEntry.ByPublisher, SeriesExclusion>>,
    onIncludeAgain: (PullListEntry.ByPublisher, SeriesExclusion) -> Unit,
) {
    if (exclusions.isEmpty()) {
        CenteredMessage(
            "No exclusions.\nLong-press a comic on your pull list, or tick titles to leave out when you add a publisher.",
            Modifier.fillMaxSize(),
        )
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(exclusions, key = { (entry, exclusion) -> "$entry|${exclusion.seriesId.value}" }) { (entry, exclusion) ->
            EditorRow(exclusion.seriesName, supporting = entry.publisherName) {
                TextButton(onClick = { onIncludeAgain(entry, exclusion) }) { Text("Include") }
            }
        }
    }
}

@Composable
private fun EditorRow(
    title: String,
    supporting: String?,
    action: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (supporting != null) Text(supporting, style = MaterialTheme.typography.labelMedium)
        }
        action()
    }
    HorizontalDivider()
}
