package com.guturner.longbox.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.guturner.longbox.ui.components.CenteredMessage
import com.guturner.longbox.ui.components.WindowFrame
import com.guturner.longbox.ui.session.ChangeServerDialog
import com.guturner.longbox.ui.session.ConnectScreen
import com.guturner.longbox.ui.session.ServerChoice

/**
 * Root of the clients that can use any server, Android and desktop (FIX-103): asks for one first, then shows
 * [LongboxApp] for it. The other parameters are [LongboxApp]'s.
 */
@Composable
fun LongboxDeviceApp(
    device: AppGraph.OnDevice,
    platform: PlatformServices,
    pendingContainerId: String? = null,
    onContainerNavConsumed: () -> Unit = {},
    signInReturnedTo: String? = null,
    onSignInReturnConsumed: () -> Unit = {},
) {
    val state by device.state.collectAsStateWithLifecycle()
    // Counts the times it's been opened, so each starts from the address in use.
    var changes by rememberSaveable { mutableIntStateOf(0) }
    var isChanging by rememberSaveable { mutableStateOf(false) }

    when (val now = state) {
        AppGraph.OnDevice.State.Opening -> Bare(platform) { CenteredMessage("Opening your longbox…") }

        AppGraph.OnDevice.State.NoServer -> Bare(platform) { ConnectScreen(viewModel(key = "first-server") { device.newServerConnectionViewModel() }) }

        is AppGraph.OnDevice.State.Connected -> {
            val changeServer = if (isChanging) viewModel(key = "change-server-$changes") { device.newServerConnectionViewModel(now.address) } else null
            key(now.graph) {
                // Each server's screens keep their own view models, so none carries over to the next server. They're held by
                // a view model themselves, to outlive a rotation of the phone.
                val screens = viewModel(key = "server-${now.graph.hashCode()}") { ServerScreens() }
                val server = remember {
                    ServerChoice(now.address) {
                        changes++
                        isChanging = true
                    }
                }
                CompositionLocalProvider(LocalViewModelStoreOwner provides screens) {
                    LongboxApp(now.graph, platform, pendingContainerId, onContainerNavConsumed, signInReturnedTo, onSignInReturnConsumed, server) {
                        if (changeServer != null) ChangeServerDialog(changeServer, onDismiss = { isChanging = false })
                    }
                }
            }
        }
    }
}

private class ServerScreens :
    ViewModel(),
    ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()

    override fun onCleared() = viewModelStore.clear()
}

/** A screen from before there's a server, and so before the user's own theme is known: the system's will do. */
@Composable
private fun Bare(
    platform: PlatformServices,
    content: @Composable () -> Unit,
) = CompositionLocalProvider(LocalPlatform provides platform) {
    LongboxTheme(isDark = isSystemInDarkTheme()) { WindowFrame(platform.windowControls, content) }
}
