package com.guturner.longbox.ui.logging

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.guturner.longbox.domain.logging.entities.AppLoggerEntry
import com.guturner.longbox.ui.components.relativeTime

/** The in-app log buffer, newest first (FEAT-12). */
@Composable
internal fun LogViewerDialog(
    entries: List<AppLoggerEntry>,
    onDismiss: () -> Unit,
) {
    val capturedNow = remember { entries.lastOrNull()?.addedAtEpochMillis?.plus(1) ?: 0L }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("App logs (${entries.size})") },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        text = {
            if (entries.isEmpty()) {
                Text("No log entries yet.", style = MaterialTheme.typography.bodySmall)
            } else {
                LazyColumn(Modifier.height(360.dp)) {
                    items(entries.reversed()) { e ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                e.logLevel.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = when (e.logLevel) {
                                    'E' -> MaterialTheme.colorScheme.error
                                    'W' -> MaterialTheme.colorScheme.tertiary
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.width(12.dp),
                            )
                            Text(
                                relativeTime(e.addedAtEpochMillis, capturedNow),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(60.dp),
                            )
                            Text(
                                "[${e.tag}] ${e.message}",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        },
    )
}
