package com.guturner.longbox.ui.session

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.guturner.longbox.presentation.session.views.SessionViewModel
import com.guturner.longbox.ui.LocalPlatform
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import longbox.shared.ui.generated.resources.Res
import longbox.shared.ui.generated.resources.longbox_logo
import org.jetbrains.compose.resources.painterResource

@Composable
fun SignInScreen(
    viewModel: SessionViewModel,
    /** Null where the app belongs to one server (web). */
    server: ServerChoice? = null,
) {
    val platform = LocalPlatform.current
    val scope = rememberCoroutineScope()
    var signingIn by remember { mutableStateOf<Job?>(null) }
    val message by viewModel.message.collectAsStateWithLifecycle()

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            painter = painterResource(Res.drawable.longbox_logo),
            contentDescription = "Longbox",
            modifier = Modifier.size(160.dp),
        )
        Text("Your comic collection, on every screen.", color = MaterialTheme.colorScheme.onBackground)
        Button(
            onClick = {
                // The browser tab may have been closed, so pressing it again starts over.
                signingIn?.cancel()
                signingIn = scope.launch { platform.openSignIn(viewModel::signInPage)?.let(viewModel::onSignInReturned) }
            },
        ) {
            Text("Sign in with Google")
        }
        message?.let { Text(it.text, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
        if (server != null) {
            Text(server.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = server.onChange) { Text("Change server") }
        }
    }
}
