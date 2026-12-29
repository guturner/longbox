package com.guturner.longbox.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.guturner.longbox.presentation.debugging.states.DebugDumpState
import com.guturner.longbox.presentation.debugging.views.DebugDumpViewModel
import com.guturner.longbox.ui.LocalPlatform

/** Where Settings → Debug Tools leads (#155). */
internal class DebugTools(
    val dump: DebugDumpViewModel,
    val onOpenApiMonitor: () -> Unit,
    val onOpenLogs: () -> Unit,
)

@Composable
internal fun DebugToolButtons(tools: DebugTools) {
    val platform = LocalPlatform.current
    val state by tools.dump.state.collectAsStateWithLifecycle()
    val isWorking = state == DebugDumpState.Working

    OutlinedButton(onClick = tools.onOpenApiMonitor, modifier = Modifier.fillMaxWidth()) { Text("API Monitor") }
    OutlinedButton(onClick = tools.onOpenLogs, modifier = Modifier.fillMaxWidth()) { Text("Logs") }
    platform.fileSaver?.let { saver ->
        OutlinedButton(
            onClick = { tools.dump.dump(platform.environment) { saver.save(it.fileName, it.bytes) } },
            enabled = !isWorking,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (isWorking) "Gathering…" else "Debug Dump") }
        val (message, color) = when (val current = state) {
            is DebugDumpState.Saved -> "Saved ${current.fileName}" to MaterialTheme.colorScheme.primary

            DebugDumpState.Failed -> "Couldn't save the debug dump" to MaterialTheme.colorScheme.error

            DebugDumpState.Idle, DebugDumpState.Working ->
                "A Debug Dump will generate a .zip file with your Longbox server's health, the last 60 minutes of Longbox logs, " +
                    "and your current API usage metrics. Sign-in tokens are scrubbed." to MaterialTheme.colorScheme.onSurfaceVariant
        }
        Text(message, style = MaterialTheme.typography.bodySmall, color = color)
    }
}
