package com.guturner.longbox.ui.logging

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.guturner.longbox.domain.logging.entities.AppLoggerEntry
import com.guturner.longbox.presentation.logging.states.LogsState
import com.guturner.longbox.presentation.logging.views.LogsViewModel
import com.guturner.longbox.ui.components.SearchTextField
import com.guturner.longbox.ui.components.relativeTime
import com.guturner.longbox.ui.navigation.LongboxNavigationBar
import com.guturner.longbox.ui.navigation.NavigationActions

/** The app's log, newest first, from Settings → Debug Tools (FEAT-12, #155). Picking an entry opens it. */
@Composable
internal fun LogsScreen(
    viewModel: LogsViewModel,
    navigation: NavigationActions,
    nowMillis: () -> Long,
    onOpenEntry: (AppLoggerEntry) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Typing is kept here: the state comes back a moment later, and would move the cursor. It starts from the state,
    // so coming back from an entry finds the search as it was.
    var text by remember { mutableStateOf(viewModel.state.value.query) }
    Scaffold(topBar = { LongboxNavigationBar(title = "Logs", navigation = navigation) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            SearchTextField(
                value = text,
                onValueChange = {
                    text = it
                    viewModel.search(it)
                },
                placeholder = "Type to search",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            )
            Text(
                countOf(state),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            // Read again whenever the log changes, so ages keep up with it.
            val now = remember(state) { nowMillis() }
            LazyColumn(Modifier.fillMaxSize()) {
                items(state.entries, key = { it.id }) { entry ->
                    LogRow(entry, now, onClick = { onOpenEntry(entry) })
                    HorizontalDivider()
                }
            }
        }
    }
}

private fun countOf(state: LogsState): String = when {
    state.total == 0 -> "No log entries yet."
    state.query.isBlank() -> "${state.total} entries"
    state.entries.isEmpty() -> "No entries match"
    else -> "${state.entries.size} of ${state.total} entries"
}

@Composable
private fun LogRow(
    entry: AppLoggerEntry,
    now: Long,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Open", onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(entry.levelName, style = MaterialTheme.typography.labelSmall, color = levelColor(entry.logLevel), modifier = Modifier.width(44.dp))
        Column(Modifier.weight(1f)) {
            Text("[${entry.tag}] ${entry.message}", style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            entry.fields[HINT]?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(relativeTime(entry.addedAtEpochMillis, now), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** What a failure usually means, which the row shows under the message. */
private const val HINT = "hint"

@Composable
internal fun levelColor(logLevel: Char): Color = when (logLevel) {
    'E' -> MaterialTheme.colorScheme.error
    'W' -> MaterialTheme.colorScheme.tertiary
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}
