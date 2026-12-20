package com.guturner.longbox.ui.collecting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.presentation.collecting.states.ComicBookAliasEditorState

internal const val ALIAS_TITLE_FIELD_TAG = "alias-title"
internal const val ALIAS_ISSUE_NUMBER_FIELD_TAG = "alias-issue-number"
internal const val ALIAS_SAVE_TAG = "alias-save"
internal const val ALIAS_CLEAR_TAG = "alias-clear"

/**
 * The user's own title and issue number for [comic] (FEAT-48), to sort and search their copies by, as an arc's alias
 * is for the arc (FEAT-46). The catalog's show under each field; a field left blank keeps the catalog's.
 */
@Composable
internal fun ComicBookAliasDialog(
    comic: ComicBook,
    state: ComicBookAliasEditorState,
    onTitleChange: (String) -> Unit,
    onIssueNumberChange: (String) -> Unit,
    onSave: () -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Alias") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Your own title and issue number for every copy of this issue, to sort and search by. Leave one blank to use the catalog's.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = state.title,
                    onValueChange = onTitleChange,
                    singleLine = true,
                    enabled = !state.isSaving,
                    label = { Text("Title alias (optional)") },
                    supportingText = { Text("Catalog: ${comic.series.name}") },
                    modifier = Modifier.fillMaxWidth().testTag(ALIAS_TITLE_FIELD_TAG),
                )
                OutlinedTextField(
                    value = state.issueNumber,
                    onValueChange = onIssueNumberChange,
                    singleLine = true,
                    enabled = !state.isSaving,
                    label = { Text("Issue number alias (optional)") },
                    supportingText = { Text("Catalog: #${comic.issueNumber.raw}") },
                    modifier = Modifier.fillMaxWidth().testTag(ALIAS_ISSUE_NUMBER_FIELD_TAG),
                )
                (state.problem ?: state.message?.text)?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onSave, enabled = state.canSave, modifier = Modifier.testTag(ALIAS_SAVE_TAG)) {
                Text(if (state.isSaving) "Saving…" else "Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onClear, enabled = !state.isSaving, modifier = Modifier.testTag(ALIAS_CLEAR_TAG)) { Text("Clear") }
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
