package com.guturner.longbox.ui.tagging

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.tagging.states.StoryArcBuilderState
import com.guturner.longbox.presentation.tagging.states.StoryArcBuilderStep
import com.guturner.longbox.presentation.tagging.states.StoryArcSource
import com.guturner.longbox.presentation.tagging.views.StoryArcBuilderViewModel
import com.guturner.longbox.ui.components.SearchTextField

/**
 * "Add an arc", step by step like the pull list builder (FEAT-33): (1) search the catalog's story arcs
 * and events, or choose to make your own, then (2) its fields and a colour. Also edits an arc.
 */
@Composable
internal fun StoryArcBuilderDialog(
    state: StoryArcBuilderState,
    viewModel: StoryArcBuilderViewModel,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(state.isDone) { if (state.isDone) onDismiss() }
    val editing = state.editingId != null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    editing -> "Edit arc"
                    state.step == StoryArcBuilderStep.CHOOSE -> "Add a story arc"
                    state.source == StoryArcSource.CATALOG -> "Add catalog arc"
                    else -> "Make your own arc"
                },
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (state.step) {
                    StoryArcBuilderStep.CHOOSE -> ChooseStep(state, viewModel)

                    StoryArcBuilderStep.DETAILS -> if (state.source ==
                        StoryArcSource.CATALOG
                    ) {
                        CatalogDetails(state, viewModel)
                    } else {
                        CustomDetails(state, viewModel)
                    }
                }
                state.message?.let { Text(it.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            if (state.step == StoryArcBuilderStep.DETAILS) {
                TextButton(onClick = viewModel::save, enabled = state.canSave) { Text(if (editing) "Save" else "Add") }
            }
        },
        dismissButton = {
            if (state.step == StoryArcBuilderStep.DETAILS && !editing) {
                TextButton(onClick = viewModel::back) { Text("Back") }
            } else {
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@Composable
private fun ChooseStep(
    state: StoryArcBuilderState,
    viewModel: StoryArcBuilderViewModel,
) {
    SearchTextField(
        value = state.query,
        onValueChange = viewModel::updateQuery,
        placeholder = "Search arcs and events…",
        modifier = Modifier.fillMaxWidth(),
    )
    // Until there's enough to search on, offer arcs the user's comics are already in.
    val searching = state.query.trim().length >= StoryArcBuilderViewModel.MIN_QUERY_LENGTH
    val results = if (searching) state.results else Loadable.Ready(state.suggested)
    when (results) {
        Loadable.Loading -> Hint("Searching…")

        is Loadable.Failed -> Hint(results.message.text)

        is Loadable.Ready -> when {
            results.value.isNotEmpty() -> {
                if (!searching) Hint("Arcs your comics are in")
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                    items(results.value, key = { "${it.id.source}:${it.id.value}" }) { arc ->
                        ResultRow(arc, saved = arc.id in state.savedCatalogIds) { viewModel.selectCatalogArc(arc) }
                    }
                }
            }

            searching -> Hint("No arcs match.")

            // Says why nothing is offered, so an empty list doesn't look broken.
            else -> Hint("Your comics' arcs are all on your list. Type at least ${StoryArcBuilderViewModel.MIN_QUERY_LENGTH} letters to search.")
        }
    }
    TextButton(onClick = viewModel::startCustomArc, modifier = Modifier.fillMaxWidth()) {
        Text(if (state.query.isBlank()) "Make your own arc instead" else "Make your own arc called \"${state.query.trim()}\"")
    }
}

@Composable
private fun ResultRow(
    arc: StoryArcRef,
    saved: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = !saved, onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(arc.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (saved) Text("In your arcs", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun CatalogDetails(
    state: StoryArcBuilderState,
    viewModel: StoryArcBuilderViewModel,
) {
    Text(state.name, style = MaterialTheme.typography.titleMedium)
    when {
        state.catalogArc == Loadable.Loading -> Hint("Loading…")
        state.catalogArc is Loadable.Failed -> Hint("Couldn't load its description; it can still be added.")
        state.description.isNotBlank() -> Text(state.description, style = MaterialTheme.typography.bodyMedium, maxLines = 6)
    }
    AliasField(state, viewModel)
    Text("Badge colour", style = MaterialTheme.typography.labelLarge)
    ArcColorPicker(state.color, viewModel::chooseColor)
    if (state.alias.isNotEmpty()) {
        state.problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    }
}

/** The user's own name for the arc (FEAT-46): the arc keeps its name, and the library can sort and search by this. */
@Composable
private fun AliasField(
    state: StoryArcBuilderState,
    viewModel: StoryArcBuilderViewModel,
) {
    OutlinedTextField(
        value = state.alias,
        onValueChange = viewModel::updateAlias,
        singleLine = true,
        label = { Text("Alias (optional)") },
        supportingText = { Text("Your own name for it, to sort and search by") },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun CustomDetails(
    state: StoryArcBuilderState,
    viewModel: StoryArcBuilderViewModel,
) {
    OutlinedTextField(
        value = state.name,
        onValueChange = viewModel::updateName,
        singleLine = true,
        label = { Text("Name") },
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = state.description,
        onValueChange = viewModel::updateDescription,
        label = { Text("Description (optional)") },
        minLines = 2,
        maxLines = 5,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = state.imageUrl,
        onValueChange = viewModel::updateImageUrl,
        singleLine = true,
        label = { Text("Image link (optional)") },
        placeholder = { Text("https://…") },
        modifier = Modifier.fillMaxWidth(),
    )
    AliasField(state, viewModel)
    Text("Badge colour", style = MaterialTheme.typography.labelLarge)
    ArcColorPicker(state.color, viewModel::chooseColor)
    // Say what's wrong once there's something to check, not on an empty form.
    if (state.name.isNotEmpty() || state.imageUrl.isNotEmpty() || state.alias.isNotEmpty()) {
        state.problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
