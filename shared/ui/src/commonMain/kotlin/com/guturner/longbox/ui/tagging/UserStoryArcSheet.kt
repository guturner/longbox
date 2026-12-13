package com.guturner.longbox.ui.tagging

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.constants.UserStoryArcColor
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.presentation.tagging.states.ArcAttachment
import com.guturner.longbox.presentation.tagging.states.UserStoryArcChoice

/**
 * Attaches arcs from the user's list to one comic or a selection (FEAT-33). Tapping an arc toggles
 * it for all of them; a new arc of the user's own can be made here and is attached straight away.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UserStoryArcSheet(
    title: String,
    choices: List<UserStoryArcChoice>,
    busyArcIds: Set<UserStoryArcId>,
    onToggle: (UserStoryArc) -> Unit,
    onCreate: (UserStoryArcDraft) -> Unit,
    onManageArcs: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var color by remember { mutableStateOf<UserStoryArcColor?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            if (choices.isEmpty()) {
                Text(
                    "Your arcs list is empty. Add one from the catalog, or make your own below.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                items(choices, key = { it.arc.id.value }) { choice ->
                    val busy = choice.arc.id in busyArcIds
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !busy) { onToggle(choice.arc) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (busy) {
                            CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
                        } else {
                            TriStateCheckbox(state = choice.attachment.toggleableState(), onClick = { onToggle(choice.arc) })
                        }
                        ArcDot(choice.arc.color, 12.dp)
                        Column(Modifier.weight(1f)) {
                            Text(choice.arc.displayName, style = MaterialTheme.typography.bodyLarge)
                            choice.arc.catalogId?.let { catalogId ->
                                Text(
                                    "${catalogId.source.displayName} arc",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            HorizontalDivider()
            if (creating) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("New arc's name") },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                Spacer(Modifier.height(8.dp))
                ArcColorPicker(color) { color = it }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { creating = false }) { Text("Cancel") }
                    TextButton(
                        onClick = {
                            onCreate(UserStoryArcDraft(name, color = color))
                            creating = false
                            name = ""
                            color = null
                        },
                        enabled = UserStoryArcDraft(name).problem == null,
                    ) { Text("Create and add") }
                }
            } else {
                TextButton(onClick = { creating = true }, modifier = Modifier.fillMaxWidth()) { Text("+ New arc") }
                TextButton(onClick = onManageArcs, modifier = Modifier.fillMaxWidth()) { Text("Find catalog arcs…") }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

private fun ArcAttachment.toggleableState() = when (this) {
    ArcAttachment.ALL -> ToggleableState.On
    ArcAttachment.SOME -> ToggleableState.Indeterminate
    ArcAttachment.NONE -> ToggleableState.Off
}
