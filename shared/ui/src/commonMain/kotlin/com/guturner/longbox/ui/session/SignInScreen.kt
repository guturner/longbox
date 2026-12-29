package com.guturner.longbox.ui.session

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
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
        Text("Your comic collection on any device.", color = MaterialTheme.colorScheme.onBackground)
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
        if (server != null) ServerLine(server)
    }
}

/** The server in use; its address is a link to changing it (#234). */
@Composable
private fun ServerLine(server: ServerChoice) {
    val style = MaterialTheme.typography.bodySmall
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    val underline = MaterialTheme.colorScheme.primary
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Longbox Server:", style = style, color = color)
        Text(
            server.address,
            style = style,
            color = color,
            modifier = Modifier
                .weight(1f, fill = false)
                .minimumInteractiveComponentSize()
                .clickable(onClickLabel = "Change server", role = Role.Button, onClick = server.onChange)
                // Drawn rather than a text decoration, which would take the text's color instead of the theme's purple.
                .drawBehind {
                    val y = size.height - 0.5.dp.toPx()
                    drawLine(underline, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                },
        )
    }
}
