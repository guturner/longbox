package com.guturner.longbox.ui.session

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.guturner.longbox.presentation.session.states.ServerConnectionState
import com.guturner.longbox.presentation.session.views.ServerConnectionViewModel
import com.guturner.longbox.ui.LocalPlatform
import kotlinx.coroutines.launch
import longbox.shared.ui.generated.resources.Res
import longbox.shared.ui.generated.resources.longbox_logo
import org.jetbrains.compose.resources.painterResource

/** A fresh install's first screen: where's your server? (FIX-103) */
@Composable
internal fun ConnectScreen(viewModel: ServerConnectionViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val connect = rememberConnect(viewModel)
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding().verticalScroll(rememberScrollState()).padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(painterResource(Res.drawable.longbox_logo), contentDescription = "Longbox", modifier = Modifier.size(160.dp))
        Text("Connect to your server", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground)
        Text(
            "Longbox keeps your collection on a server you run yourself. Type its address to begin.",
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onBackground,
        )
        AddressField(state, viewModel::setAddress, connect)
        Button(onClick = connect, enabled = !state.isConnecting) { Text(if (state.isConnecting) "Connecting…" else "Connect") }
        Text(
            "Don't have one yet? See github.com/guturner/longbox",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Pointing a device that already has a server at another address, or another server. */
@Composable
internal fun ChangeServerDialog(
    viewModel: ServerConnectionViewModel,
    onDismiss: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val connect = rememberConnect(viewModel)
    LaunchedEffect(state.isDone) { if (state.isDone) onDismiss() }
    if (state.asksToStartOver) {
        AlertDialog(
            onDismissRequest = viewModel::keepCurrentServer,
            title = { Text("Move to a different server?") },
            text = {
                Text(
                    "That doesn't look like the server you've been using. This device will forget its copy of the library, along with any scans and " +
                        "changes that haven't synced, and you'll sign in again. Nothing on your current server changes.",
                )
            },
            confirmButton = { TextButton(onClick = viewModel::startOver) { Text("Forget and move") } },
            dismissButton = { TextButton(onClick = viewModel::keepCurrentServer) { Text("Cancel") } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Change server") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("If your server has a new address, type it here. Your library stays as it is.")
                AddressField(state, viewModel::setAddress, connect)
            }
        },
        confirmButton = { TextButton(onClick = connect, enabled = !state.isConnecting) { Text(if (state.isConnecting) "Connecting…" else "Connect") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Connects once the platform has asked for whatever it needs to reach the address. */
@Composable
private fun rememberConnect(viewModel: ServerConnectionViewModel): () -> Unit {
    val platform = LocalPlatform.current
    val scope = rememberCoroutineScope()
    return {
        scope.launch {
            viewModel.host?.let { platform.prepareToReach(it) }
            viewModel.connect()
        }
    }
}

@Composable
private fun AddressField(
    state: ServerConnectionState,
    onChange: (String) -> Unit,
    onConnect: () -> Unit,
) = OutlinedTextField(
    value = state.address,
    onValueChange = onChange,
    label = { Text("Server address") },
    placeholder = { Text("longbox.example.com") },
    singleLine = true,
    isError = state.message != null,
    supportingText = state.message?.let { message -> { Text(message.text) } },
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
    keyboardActions = KeyboardActions(onGo = { onConnect() }),
    modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
)
