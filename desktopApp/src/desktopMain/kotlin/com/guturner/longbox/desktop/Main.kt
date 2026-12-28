package com.guturner.longbox.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.guturner.longbox.domain.collecting.entities.Clock
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.debugging.entities.ClientEnvironment
import com.guturner.longbox.ui.AppGraph
import com.guturner.longbox.ui.FileSaver
import com.guturner.longbox.ui.LongboxDeviceApp
import com.guturner.longbox.ui.PlatformServices
import com.guturner.longbox.ui.QrLabelOutput
import com.guturner.longbox.ui.ScannerContent
import com.guturner.longbox.ui.components.WindowControls
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.awt.Desktop
import java.net.URI
import java.time.LocalDate

// APP_VERSION is generated into Version.kt at build time from the DESKTOP_VERSION env var.

fun main() {
    // %APPDATA%\Longbox — roaming AppData, never touched by jpackage's per-user MSI uninstall.
    // (jpackage installs to %LOCALAPPDATA%\Longbox and wipes it; %APPDATA% is safe.)
    val appDir = appDataDir()
    val device = AppGraph.OnDevice(
        engine = OkHttp.create(),
        tokens = WindowsCredentialTokenStore(),
        localStore = FileKeyValueStore(appDir),
        appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        clock = Clock { LocalDate.now().let { CalendarDate(it.year, it.monthValue, it.dayOfMonth) } },
        nowMillis = System::currentTimeMillis,
        presetServer = { serverFromProperties(appDir) },
    )
    val signIn = LoopbackSignIn()

    application {
        val platform = remember {
            object : PlatformServices {
                override suspend fun openSignIn(pageFor: suspend (returnTo: String) -> String?): String? = signIn.open(pageFor)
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
            }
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
                LongboxDeviceApp(device, windowPlatform)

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
            }
        }
    }
}
