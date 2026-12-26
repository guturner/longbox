package com.guturner.longbox.ui.tasking

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.guturner.longbox.presentation.tasking.states.FinishedTaskLine
import com.guturner.longbox.presentation.tasking.states.TaskLine
import com.guturner.longbox.presentation.tasking.views.TasksViewModel
import com.guturner.longbox.ui.components.CenteredMessage
import com.guturner.longbox.ui.components.relativeTime
import com.guturner.longbox.ui.navigation.LongboxNavigationBar
import com.guturner.longbox.ui.navigation.NavigationActions

/** Everything working in the background (FEAT-52), from Menu → Tasks or any "Syncing…" message. */
@Composable
internal fun TasksScreen(
    viewModel: TasksViewModel,
    navigation: NavigationActions,
    nowMillis: () -> Long,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var stopping by remember { mutableStateOf<TaskLine?>(null) }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it.text)
            viewModel.dismissMessage()
        }
    }

    Scaffold(
        topBar = { LongboxNavigationBar(title = "Tasks", navigation = navigation) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (state.active.isEmpty() && state.finished.isEmpty()) {
            CenteredMessage("Nothing is running.\nScans, syncs and moves show here while they work.", Modifier.padding(padding))
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "active") { Text("Running and waiting", style = MaterialTheme.typography.titleSmall) }
                if (state.active.isEmpty()) {
                    item(key = "active-none") { Text("Nothing is running.", style = MaterialTheme.typography.bodyMedium) }
                }
                items(state.active, key = { "active-${it.id.value}" }) { task ->
                    ActiveTask(
                        task,
                        onPause = { viewModel.pause(task.id) },
                        onResume = { viewModel.resume(task.id) },
                        onStop = { if (task.stopWarning == null) viewModel.stop(task.id) else stopping = task },
                    )
                }
                if (state.finished.isNotEmpty()) {
                    item(key = "finished") {
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Finished", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            TextButton(onClick = viewModel::clearFinished) { Text("Clear") }
                        }
                    }
                }
                items(state.finished, key = { "finished-${it.id.value}" }) { FinishedTask(it, nowMillis()) }
            }
        }
    }

    stopping?.let { task ->
        AlertDialog(
            onDismissRequest = { stopping = null },
            title = { Text("Stop this task?") },
            text = { Text("${task.title}\n\n${task.stopWarning.orEmpty()}") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.stop(task.id)
                        stopping = null
                    },
                ) { Text("Stop") }
            },
            dismissButton = { TextButton(onClick = { stopping = null }) { Text("Keep") } },
        )
    }
}

@Composable
private fun ActiveTask(
    task: TaskLine,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(task.title, style = MaterialTheme.typography.bodyLarge)
                Text(task.status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                task.progress?.let { progress -> LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth()) }
            }
            // Each says which task it's for, since every line has the same two buttons.
            if (task.isPaused) {
                IconButton(onClick = onResume) { Icon(Icons.Filled.PlayArrow, contentDescription = "Resume ${task.title}") }
            } else {
                IconButton(onClick = onPause) { Icon(Icons.Filled.Pause, contentDescription = "Pause ${task.title}") }
            }
            IconButton(onClick = onStop, enabled = task.canStop) { Icon(Icons.Filled.Stop, contentDescription = "Stop ${task.title}") }
        }
    }
}

@Composable
private fun FinishedTask(
    task: FinishedTaskLine,
    nowMillis: Long,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Text(task.title, style = MaterialTheme.typography.bodyMedium)
        Text(
            "${task.outcome} · ${relativeTime(task.finishedAtEpochMillis, nowMillis)}",
            style = MaterialTheme.typography.bodySmall,
            color = if (task.hasFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
