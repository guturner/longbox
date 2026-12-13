package com.guturner.longbox.ui.tagging

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.guturner.longbox.domain.tagging.constants.UserStoryArcSortField
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort

/**
 * Picks the order of the arcs list (FIX-98): one level of the library's sort dialog, by name or alias, either way
 * round. Reset goes back to the default, by alias A to Z. Saved for every device.
 */
@Composable
internal fun StoryArcSortDialog(
    current: UserStoryArcSort,
    onApply: (UserStoryArcSort) -> Unit,
    onDismiss: () -> Unit,
) {
    var sort by remember(current) { mutableStateOf(current) }
    var fieldOpen by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sort arcs") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Sort by", style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(44.dp))
                    Box(Modifier.weight(1f)) {
                        TextButton(onClick = { fieldOpen = true }) { Text(sort.field.label) }
                        DropdownMenu(expanded = fieldOpen, onDismissRequest = { fieldOpen = false }) {
                            UserStoryArcSortField.entries.forEach { field ->
                                DropdownMenuItem(
                                    text = { Text(field.label) },
                                    onClick = {
                                        fieldOpen = false
                                        sort = sort.copy(field = field)
                                    },
                                )
                            }
                        }
                    }
                    TextButton(onClick = { sort = sort.copy(ascending = !sort.ascending) }) {
                        Text(if (sort.ascending) "↑ Asc" else "↓ Desc")
                    }
                }
                if (sort.field == UserStoryArcSortField.ALIAS) {
                    Text(
                        "Arcs without an alias go by their name.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = { onApply(UserStoryArcSort.DEFAULT) }) { Text("Reset") }
                TextButton(onClick = { onApply(sort) }) { Text("Apply") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

internal val UserStoryArcSortField.label: String
    get() = when (this) {
        UserStoryArcSortField.NAME -> "Name"
        UserStoryArcSortField.ALIAS -> "Alias"
    }
