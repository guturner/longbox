package com.guturner.longbox.ui.pulling

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.pulling.states.PullListBuilderState
import com.guturner.longbox.presentation.pulling.states.PullListBuilderStep
import com.guturner.longbox.presentation.pulling.states.PullListEntryKind
import com.guturner.longbox.presentation.pulling.views.PullListBuilderViewModel

/**
 * Step-by-step "add to pull list": (1) a publisher or a title from catalog search, then (2) an
 * optional issue range for a title, or (3) titles to leave out of a publisher.
 */
@Composable
internal fun PullListBuilderDialog(
    state: PullListBuilderState,
    actions: PullListBuilderActions,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when (state.step) {
                    PullListBuilderStep.CHOOSE -> "Add to pull list"
                    PullListBuilderStep.ISSUE_RANGE -> "Which issues?"
                    PullListBuilderStep.EXCLUSIONS -> "Leave any titles out?"
                },
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (state.step) {
                    PullListBuilderStep.CHOOSE -> ChooseStep(state, actions)
                    PullListBuilderStep.ISSUE_RANGE -> IssueRangeStep(state, actions)
                    PullListBuilderStep.EXCLUSIONS -> ExclusionsStep(state, actions)
                }
                state.draft?.let { draft ->
                    Text(
                        "Adds: ${draft.displayName}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        confirmButton = {
            if (state.step != PullListBuilderStep.CHOOSE) {
                TextButton(
                    onClick = { if (actions.onSave()) onDismiss() },
                    enabled = state.draft != null,
                ) { Text("Add") }
            }
        },
        dismissButton = {
            if (state.step == PullListBuilderStep.CHOOSE) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
            } else {
                TextButton(onClick = actions.onBack) { Text("Back") }
            }
        },
    )
}

@Composable
private fun ChooseStep(
    state: PullListBuilderState,
    actions: PullListBuilderActions,
) {
    val publishers = state.kind == PullListEntryKind.PUBLISHER
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = publishers, onClick = { actions.onChooseKind(PullListEntryKind.PUBLISHER) }, label = { Text("Publisher") })
        FilterChip(selected = !publishers, onClick = { actions.onChooseKind(PullListEntryKind.TITLE) }, label = { Text("Title") })
    }
    OutlinedTextField(
        value = state.query,
        onValueChange = actions.onQueryChange,
        singleLine = true,
        placeholder = { Text(if (publishers) "Search publishers…" else "Search titles…") },
        modifier = Modifier.fillMaxWidth(),
    )
    // Until there's enough to search on, offer what's already in the collection.
    val searching = state.query.trim().length >= PullListBuilderViewModel.MIN_QUERY_LENGTH
    if (publishers) {
        val results = if (searching) state.publisherResults else Loadable.Ready(state.suggestedPublishers)
        ResultList(results, searching, emptyText = "No publishers match.", key = { it.id.value }) { publisher ->
            ResultRow(publisher.name, supporting = null) { actions.onSelectPublisher(publisher) }
        }
    } else {
        val results = if (searching) state.seriesResults else Loadable.Ready(state.suggestedSeries)
        ResultList(results, searching, emptyText = "No titles match.", key = { it.id.value }) { series ->
            ResultRow(series.displayName, supporting = series.publisher.name) { actions.onSelectSeries(series) }
        }
    }
}

@Composable
private fun IssueRangeStep(
    state: PullListBuilderState,
    actions: PullListBuilderActions,
) {
    val series = state.selectedSeries ?: return
    Text(series.displayName, style = MaterialTheme.typography.titleSmall)
    Text(series.publisher.name, style = MaterialTheme.typography.labelMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = state.fromIssue,
            onValueChange = actions.onFromIssueChange,
            singleLine = true,
            label = { Text("From issue") },
            placeholder = { Text("First") },
            isError = !state.isRangeValid,
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            value = state.toIssue,
            onValueChange = actions.onToIssueChange,
            singleLine = true,
            label = { Text("To issue") },
            placeholder = { Text("All") },
            isError = !state.isRangeValid,
            modifier = Modifier.weight(1f),
        )
    }
    Text(
        if (state.isRangeValid) "Both are optional. Leave \"To issue\" empty to keep pulling new issues." else "The first issue has to come before the last.",
        style = MaterialTheme.typography.bodySmall,
        color = if (state.isRangeValid) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
    )
}

@Composable
private fun ExclusionsStep(
    state: PullListBuilderState,
    actions: PullListBuilderActions,
) {
    val publisher = state.selectedPublisher ?: return
    Text("Every new release from ${publisher.name}, except any titles you tick.", style = MaterialTheme.typography.bodyMedium)
    if (state.excludedSeries.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            state.excludedSeries.forEach { exclusion ->
                InputChip(
                    selected = true,
                    onClick = {
                        actions.onToggleExclusion(ComicBookSeriesSummary(exclusion.seriesId, exclusion.seriesName, publisher))
                    },
                    label = { Text(exclusion.seriesName) },
                    trailingIcon = { Icon(Icons.Filled.Close, contentDescription = "Include ${exclusion.seriesName}") },
                )
            }
        }
    }
    OutlinedTextField(
        value = state.exclusionQuery,
        onValueChange = actions.onExclusionQueryChange,
        singleLine = true,
        placeholder = { Text("Filter ${publisher.name} titles…") },
        modifier = Modifier.fillMaxWidth(),
    )
    ResultList(state.exclusionResults, searching = true, emptyText = "No titles match.", key = { it.id.value }) { series ->
        val excluded = state.excludedSeries.any { it.seriesId == series.id }
        Row(
            Modifier.fillMaxWidth().clickable { actions.onToggleExclusion(series) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = excluded, onCheckedChange = { actions.onToggleExclusion(series) })
            Text(series.displayName, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun <T> ResultList(
    results: Loadable<List<T>>,
    searching: Boolean,
    emptyText: String,
    key: (T) -> Any,
    row: @Composable (T) -> Unit,
) {
    when (results) {
        Loadable.Loading -> Hint("Searching…")

        is Loadable.Failed -> Hint(results.message.text)

        is Loadable.Ready -> when {
            results.value.isNotEmpty() -> {
                if (!searching) Hint("From your collection")
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                    items(results.value, key = key) { row(it) }
                }
            }

            searching -> Hint(emptyText)

            else -> Hint("Type at least ${PullListBuilderViewModel.MIN_QUERY_LENGTH} letters to search Metron.")
        }
    }
}

@Composable
private fun ResultRow(
    title: String,
    supporting: String?,
    onClick: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (supporting != null) Text(supporting, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
