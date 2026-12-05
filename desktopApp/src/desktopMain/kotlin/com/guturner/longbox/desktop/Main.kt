package com.guturner.longbox.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import com.github.javakeyring.Keyring
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.guturner.longbox.data.common.stores.KeyValueStore
import com.guturner.longbox.data.common.stores.TokenStore
import com.guturner.longbox.data.session.entities.SessionTransport
import com.guturner.longbox.data.session.entities.StoredTokens
import com.guturner.longbox.domain.collecting.entities.CalendarDate
import com.guturner.longbox.domain.collecting.entities.Clock
import com.guturner.longbox.ui.AppGraph
import com.guturner.longbox.ui.LongboxApp
import com.guturner.longbox.ui.PlatformServices
import com.guturner.longbox.ui.ScannerContent
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import java.awt.Color
import java.awt.Desktop
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDate
import java.util.Properties
import javax.imageio.ImageIO

// APP_VERSION is generated into Version.kt at build time from the DESKTOP_VERSION env var.
private const val RELEASES_API = "https://api.github.com/repos/guturner/longbox/releases/latest"
private const val DEFAULT_SERVER_URL = "https://longbox.local"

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
                ): ImageBitmap? = runCatching {
                    val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.H)
                    val bits = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
                    val img = BufferedImage(sizePx, sizePx, BufferedImage.TYPE_INT_RGB)
                    for (x in 0 until sizePx) {
                        for (y in 0 until sizePx) {
                            img.setRGB(x, y, if (bits[x, y]) Color.BLACK.rgb else Color.WHITE.rgb)
                        }
                    }
                    if (logoBytes != null || centerText != null) {
                        val g = img.createGraphics()
                        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
                        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
                        val fontSize = (sizePx * 0.052).toInt()
                        g.font = java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.BOLD, fontSize)
                        val fm = g.fontMetrics
                        val logoSize = (sizePx * 0.18).toInt()
                        val padding = (sizePx * 0.03).toInt()
                        val textLineH = if (centerText != null) fm.height else 0
                        val padW = logoSize + padding * 2
                        val padH = logoSize + padding * 2 + (if (centerText != null) padding + textLineH else 0)
                        val padLeft = (sizePx - padW) / 2
                        val padTop = (sizePx - padH) / 2
                        g.color = Color.WHITE
                        g.fillRect(padLeft, padTop, padW, padH)
                        if (logoBytes != null) {
                            val logoImg = ImageIO.read(ByteArrayInputStream(logoBytes))
                            if (logoImg != null) {
                                g.drawImage(logoImg, (sizePx - logoSize) / 2, padTop + padding, logoSize, logoSize, null)
                            }
                        }
                        if (centerText != null) {
                            val textX = (sizePx - fm.stringWidth(centerText)) / 2
                            val textY = padTop + padding + logoSize + padding + fm.ascent
                            g.color = Color.BLACK
                            g.drawString(centerText, textX, textY)
                        }
                        g.dispose()
                    }
                    img.toComposeImageBitmap()
                }.getOrNull()
                override val onOpenSettings: () -> Unit = { showSettings = true }
                override val onQuit: () -> Unit = ::exitApplication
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
            WindowDraggableArea(Modifier.fillMaxSize()) {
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
                        LongboxApp(graph, platform)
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

                    // Minimal window controls: minimize and close, overlaid at top-right corner.
                    Row(
                        modifier = Modifier.align(Alignment.TopEnd).padding(end = 2.dp, top = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(0.dp),
                    ) {
                        WindowControlButton(onClick = { windowState.isMinimized = true }) { Text("−") }
                        WindowControlButton(onClick = ::exitApplication) { Text("×") }
                    }
                }
            }
        }
    }
}

@Composable
private fun WindowControlButton(
    onClick: () -> Unit,
    content: @Composable RowScope.() -> Unit,
) {
    TextButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        content = content,
    )
}

// ── Settings dialog ───────────────────────────────────────────────────────────

@androidx.compose.runtime.Composable
private fun SettingsDialog(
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

// ── Config ────────────────────────────────────────────────────────────────────

/**
 * Public identifiers only (server URL, OAuth client id/secret).
 * Stored in %APPDATA%\Longbox\longbox.properties — survives MSI reinstalls.
 */
private data class DesktopConfig(
    val serverUrl: String,
    val googleClientId: String,
    val googleClientSecret: String,
) {
    companion object {
        fun load(dir: File): DesktopConfig {
            val props = Properties()
            File(dir, "longbox.properties").takeIf { it.exists() }?.inputStream()?.use(props::load)
            return DesktopConfig(
                serverUrl = props.getProperty("serverUrl", DEFAULT_SERVER_URL),
                googleClientId = props.getProperty("googleDesktopClientId", ""),
                googleClientSecret = props.getProperty("googleDesktopClientSecret", ""),
            )
        }
    }

    fun save(dir: File) {
        val file = File(dir, "longbox.properties")
        // Preserve any keys we don't know about.
        val props = Properties()
        if (file.exists()) file.inputStream().use { props.load(it) }
        props.setProperty("serverUrl", serverUrl)
        props.setProperty("googleDesktopClientId", googleClientId)
        props.setProperty("googleDesktopClientSecret", googleClientSecret)
        file.outputStream().use { props.store(it, "Longbox desktop configuration") }
    }
}

// ── Storage ───────────────────────────────────────────────────────────────────

/**
 * %APPDATA%\Longbox — roaming user data that survives jpackage per-user MSI reinstalls.
 * Falls back to ~/.config/Longbox on non-Windows (Linux desktop app).
 */
private fun appDataDir(): File {
    val base = System.getenv("APPDATA") ?: (System.getProperty("user.home") + "/.config")
    return File(base, "Longbox").apply { mkdirs() }
}

/** Per-user app data; atomic replace so a crash can't corrupt the outbox. */
private class FileKeyValueStore(private val dir: File) : KeyValueStore {
    override suspend fun read(key: String): String? = withContext(Dispatchers.IO) {
        File(dir, "$key.json").takeIf { it.exists() }?.readText()
    }

    override suspend fun write(
        key: String,
        value: String,
    ) = withContext(Dispatchers.IO) {
        val target = File(dir, "$key.json").toPath()
        val temp = Files.createTempFile(dir.toPath(), key, ".tmp")
        Files.writeString(temp, value)
        Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        Unit
    }

    override suspend fun delete(key: String) = withContext(Dispatchers.IO) {
        File(dir, "$key.json").delete()
        Unit
    }
}

/** Windows Credential Manager (DPAPI-protected, per Windows user) via java-keyring. */
private class WindowsCredentialTokenStore : TokenStore {
    private val keyring by lazy { Keyring.create() }

    override suspend fun load(): StoredTokens? = withContext(Dispatchers.IO) {
        runCatching {
            StoredTokens(keyring.getPassword(SERVICE, "access"), keyring.getPassword(SERVICE, "refresh"))
        }.getOrNull()
    }

    override suspend fun save(tokens: StoredTokens) = withContext(Dispatchers.IO) {
        keyring.setPassword(SERVICE, "access", tokens.accessToken)
        keyring.setPassword(SERVICE, "refresh", tokens.refreshToken)
    }

    override suspend fun clear() = withContext(Dispatchers.IO) {
        runCatching { keyring.deletePassword(SERVICE, "access") }
        runCatching { keyring.deletePassword(SERVICE, "refresh") }
        Unit
    }

    private companion object {
        const val SERVICE = "Longbox"
    }
}

// ── Auto-update ───────────────────────────────────────────────────────────────

private data class ReleaseInfo(
    val version: String,
    val htmlUrl: String,
)

private suspend fun fetchLatestRelease(): ReleaseInfo? = withContext(Dispatchers.IO) {
    runCatching {
        val json = java.net.URL(RELEASES_API).readText()
        val tag = Regex(""""tag_name"\s*:\s*"([^"]+)"""").find(json)?.groupValues?.get(1) ?: return@runCatching null
        val url = Regex(""""html_url"\s*:\s*"([^"]+)"""").find(json)?.groupValues?.get(1) ?: return@runCatching null
        ReleaseInfo(tag.removePrefix("v"), url)
    }.getOrNull()
}

private fun isNewer(
    latest: String,
    current: String,
): Boolean {
    fun parse(v: String) = v.split(".").map { it.toIntOrNull() ?: 0 }
    val l = parse(latest)
    val c = parse(current)
    for (i in 0..2) {
        val lv = l.getOrElse(i) { 0 }
        val cv = c.getOrElse(i) { 0 }
        if (lv != cv) return lv > cv
    }
    return false
}
