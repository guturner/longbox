package com.guturner.longbox.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** The server to connect to and the Google desktop client, asked for on first run and from Settings. */
@Composable
internal fun SettingsDialog(
    current: DesktopConfig,
    onSave: (DesktopConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    var serverUrl by remember { mutableStateOf(current.serverUrl) }
    var clientId by remember { mutableStateOf(current.googleClientId) }
    var clientSecret by remember { mutableStateOf(current.googleClientSecret) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Server settings") },
        text = {
            Column {
                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = { serverUrl = it },
                    label = { Text("Server URL") },
                    placeholder = { Text("https://100.x.x.x  or  https://host.ts.net") },
                    singleLine = true,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = clientId,
                    onValueChange = { clientId = it },
                    label = { Text("Google OAuth Client ID") },
                    placeholder = { Text("…apps.googleusercontent.com") },
                    singleLine = true,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = clientSecret,
                    onValueChange = { clientSecret = it },
                    label = { Text("Google OAuth Client Secret") },
                    placeholder = { Text("GOCSPX-…") },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(DesktopConfig(serverUrl.trimEnd('/'), clientId.trim(), clientSecret.trim()))
                },
                enabled = serverUrl.isNotBlank(),
            ) { Text("Save & connect") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
