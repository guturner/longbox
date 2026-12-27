package com.guturner.longbox.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.domain.collecting.entities.Clock
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.debugging.entities.ClientEnvironment
import com.guturner.longbox.ui.AppGraph
import com.guturner.longbox.ui.FileSaver
import com.guturner.longbox.ui.LongboxApp
import com.guturner.longbox.ui.PlatformServices
import com.guturner.longbox.ui.QrLabelOutput
import com.guturner.longbox.ui.ScannerContent
import com.guturner.longbox.ui.components.WindowControls
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.awt.Desktop
import java.net.URI
import java.time.LocalDate

// APP_VERSION is generated into Version.kt at build time from the DESKTOP_VERSION env var.

fun main() {
    // %APPDATA%\Longbox — roaming AppData, never touched by jpackage's per-user MSI uninstall.
    // (jpackage installs to %LOCALAPPDATA%\Longbox and wipes it; %APPDATA% is safe.)
    val appDir = appDataDir()
    val initialConfig = DesktopConfig.load(appDir)

    application {
        // serverUrl drives AppGraph creation; changing it reconnects immediately.
        var serverUrl by remember { mutableStateOf(initialConfig.serverUrl) }
        // Auto-open settings on first run (URL is still the default placeholder).
        var showSettings by remember { mutableStateOf(initialConfig.serverUrl == DEFAULT_SERVER_URL) }

        val platform = remember {
            object : PlatformServices {
                override suspend fun requestGoogleIdToken(): String? {
                    val cfg = DesktopConfig.load(appDir)
                    return GoogleLoopbackSignIn(cfg.googleClientId, cfg.googleClientSecret).requestIdToken()
                }
                override val scanner: ScannerContent? = null
                override val supportsQrCode: Boolean = true
                override fun generateQrCode(
                    content: String,
                    sizePx: Int,
                    logoBytes: ByteArray?,
                    centerText: String?,
                    textAbove: Boolean,
                ): ImageBitmap? = runCatching { drawQrLabel(content, sizePx, logoBytes, centerText, textAbove).toComposeImageBitmap() }.getOrNull()
                override val qrLabelOutput: QrLabelOutput = QrLabelPrinter
                override val fileSaver: FileSaver = DesktopFileSaver()
                override val environment = ClientEnvironment(
                    platform = "Desktop",
                    appVersion = APP_VERSION,
                    system = "${System.getProperty("os.name")} ${System.getProperty("os.version")}, Java ${System.getProperty("java.version")}",
                )
                override val onOpenSettings: () -> Unit = { showSettings = true }
            }
        }

        // Cancel the previous AppGraph's scope when the URL changes so its background
        // coroutines don't outlive the graph instance.
        val prevScope = remember { arrayOf<CoroutineScope?>(null) }
        val graph = remember(serverUrl) {
            prevScope[0]?.cancel()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            prevScope[0] = scope
            AppGraph(
                engine = OkHttp.create(),
                baseUrl = serverUrl,
                transport = SessionTransport.Bearer(WindowsCredentialTokenStore()),
                localStore = FileKeyValueStore(appDir),
                appScope = scope,
                clock = Clock { LocalDate.now().let { CalendarDate(it.year, it.monthValue, it.dayOfMonth) } },
                nowMillis = System::currentTimeMillis,
            )
        }

        val windowState = rememberWindowState(width = 1280.dp, height = 860.dp)
        Window(
            onCloseRequest = ::exitApplication,
            title = "Longbox",
            state = windowState,
            undecorated = true,
        ) {
            // The OS title bar is hidden (undecorated); the shared UI draws its own from these controls,
            // and only that bar drags the window.
            val controls = remember(windowState) {
                DesktopWindowControls(
                    state = windowState,
                    onClose = ::exitApplication,
                    dragArea = { modifier, content -> WindowDraggableArea(modifier) { content() } },
                )
            }
            val windowPlatform = remember(platform, controls) {
                object : PlatformServices by platform {
                    override val windowControls: WindowControls = controls
                }
            }
            Box(Modifier.fillMaxSize()) {
                // Provide a fresh ViewModelStore each time graph changes (e.g. after URL save),
                // so all viewModel { } calls in LongboxApp are recreated with the new graph.
                val vmStore = remember(graph) { ViewModelStore() }
                DisposableEffect(vmStore) { onDispose { vmStore.clear() } }
                CompositionLocalProvider(
                    LocalViewModelStoreOwner provides object : ViewModelStoreOwner {
                        override val viewModelStore get() = vmStore
                    },
                ) {
                    LongboxApp(graph, windowPlatform)
                }

                var updateRelease by remember { mutableStateOf<ReleaseInfo?>(null) }
                LaunchedEffect(Unit) {
                    val release = fetchLatestRelease() ?: return@LaunchedEffect
                    if (isNewer(release.version, APP_VERSION)) updateRelease = release
                }
                updateRelease?.let { release ->
                    AlertDialog(
                        onDismissRequest = { updateRelease = null },
                        title = { Text("Update available") },
                        text = { Text("Longbox ${release.version} is available. Download now?") },
                        confirmButton = {
                            TextButton(onClick = {
                                Desktop.getDesktop().browse(URI(release.htmlUrl))
                                updateRelease = null
                            }) { Text("Download") }
                        },
                        dismissButton = { TextButton(onClick = { updateRelease = null }) { Text("Later") } },
                    )
                }

                if (showSettings) {
                    SettingsDialog(
                        current = DesktopConfig.load(appDir),
                        onSave = { updated ->
                            updated.save(appDir)
                            serverUrl = updated.serverUrl
                            showSettings = false
                        },
                        // Don't allow dismissing on first run until a real URL is configured.
                        onDismiss = { if (serverUrl != DEFAULT_SERVER_URL) showSettings = false },
                    )
                }
            }
        }
    }
}
