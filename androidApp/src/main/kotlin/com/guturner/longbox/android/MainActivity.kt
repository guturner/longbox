package com.guturner.longbox.android

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.lifecycleScope
import com.guturner.longbox.domain.debugging.entities.ClientEnvironment
import com.guturner.longbox.ui.AppGraph
import com.guturner.longbox.ui.FileSaver
import com.guturner.longbox.ui.LongboxDeviceApp
import com.guturner.longbox.ui.PlatformServices
import com.guturner.longbox.ui.QrLabelOutput
import com.guturner.longbox.ui.ScannerContent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private val app get() = application as LongboxApplication
    private var updateCheckDone = false

    // Registered here, before the activity starts, as Android requires of result launchers.
    private val qrLabelSaver = QrLabelSaver(this)
    private val zipFileSaver = ZipFileSaver(this)

    private val permissionRequest = registerForActivityResult(ActivityResultContracts.RequestPermission()) { permissionAnswered?.complete(Unit) }
    private var permissionAnswered: CompletableDeferred<Unit>? = null
    private val askingForPermission = Mutex()

    /** Where the browser came back to after signing in, until the app has dealt with it (FIX-103). */
    private val signInReturnedTo = mutableStateOf<String?>(null)

    // Holds a pending deep-link container UUID (longbox://containers/{uuid}) so it survives recomposition.
    private val pendingContainerId = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Asked for one after another, since Android shows only one permission prompt at a time.
        lifecycleScope.launch {
            // The pending scans status bar icon (FEAT-39) needs this grant from Android 13.
            if (Build.VERSION.SDK_INT >= 33) askFor(Manifest.permission.POST_NOTIFICATIONS)
            val server = app.device.state.filterIsInstance<AppGraph.OnDevice.State.Connected>().first().address
            Uri.parse(server).host?.let { askToReach(it) }
        }
        pendingContainerId.value = extractContainerId(intent)
        // A rotation gives the activity its old intent again, and a sign-in only works once.
        if (savedInstanceState == null) signInReturnedTo.value = extractSignIn(intent)
        val platform = object : PlatformServices {
            override suspend fun openSignIn(pageFor: suspend (returnTo: String) -> String?): String? {
                pageFor(SIGNED_IN)?.let(::openInBrowser)
                return null // the browser comes back through onNewIntent
            }
            override suspend fun prepareToReach(host: String) = askToReach(host)
            override val scanner: ScannerContent = CameraBarcodeScanner
            override val isCompactLayout: Boolean = true
            override val supportsQrCode: Boolean = true
            override fun generateQrCode(
                content: String,
                sizePx: Int,
                logoBytes: ByteArray?,
                centerText: String?,
                textAbove: Boolean,
            ): ImageBitmap? = runCatching { drawQrLabel(content, sizePx, logoBytes, centerText, textAbove).asImageBitmap() }.getOrNull()
            override val qrLabelOutput: QrLabelOutput = qrLabelSaver
            override val fileSaver: FileSaver = zipFileSaver
            override val environment = ClientEnvironment(
                platform = "Android",
                appVersion = BuildConfig.VERSION_NAME,
                system = "Android ${android.os.Build.VERSION.RELEASE}, ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}",
            )
        }
        setContent {
            LongboxDeviceApp(
                app.device,
                platform,
                pendingContainerId = pendingContainerId.value,
                onContainerNavConsumed = { pendingContainerId.value = null },
                signInReturnedTo = signInReturnedTo.value,
                onSignInReturnConsumed = { signInReturnedTo.value = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractContainerId(intent)?.let { pendingContainerId.value = it }
        extractSignIn(intent)?.let { signInReturnedTo.value = it }
    }

    /** The whole address, when the browser is back from signing in (FIX-103). */
    private fun extractSignIn(intent: Intent?): String? = intent?.dataString?.takeIf { it.substringBefore('?') == SIGNED_IN }

    /** In a tab over the app (a Custom Tab) if the browser has those, so closing it leads back here. */
    private fun openInBrowser(page: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(page)).putExtras(Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) })
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "Signing in needs a web browser", Toast.LENGTH_LONG).show()
        }
    }

    /** From Android 17, an app has to ask before it can reach a server on the home network. */
    private suspend fun askToReach(host: String) {
        if (Build.VERSION.SDK_INT >= 37 && withContext(Dispatchers.IO) { isOnLocalNetwork(host) }) askFor(ACCESS_LOCAL_NETWORK)
    }

    private suspend fun askFor(permission: String) = askingForPermission.withLock {
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) return@withLock
        val answered = CompletableDeferred<Unit>()
        permissionAnswered = answered
        permissionRequest.launch(permission)
        answered.await()
    }

    private fun extractContainerId(intent: Intent?): String? = intent?.data?.takeIf { it.scheme == "longbox" && it.host == "containers" }?.lastPathSegment

    override fun onResume() {
        super.onResume()
        // Walking in the front door is the usual "back online" moment: try to drain the outbox.
        lifecycleScope.launch { app.device.graph?.syncRepository?.syncNow() }
        // Covers coming back from the notifications prompt: post what's already waiting.
        app.pendingScansNotifier.refresh()
        if (!updateCheckDone) {
            updateCheckDone = true
            lifecycleScope.launch { checkForUpdate() }
        }
    }

    private suspend fun checkForUpdate() {
        val release = fetchLatestRelease() ?: return
        if (!isNewer(release.version, BuildConfig.VERSION_NAME)) return
        android.app.AlertDialog.Builder(this)
            .setTitle("Update available")
            .setMessage("Longbox ${release.version} is available.")
            .setPositiveButton("Download") { _, _ ->
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.htmlUrl)))
            }
            .setNegativeButton("Later", null)
            .show()
    }

    private companion object {
        /** Matches the manifest's intent filter, and the server's list of where it may send a browser. */
        const val SIGNED_IN = "longbox://signed-in"

        /** Manifest.permission has it only from API 37. */
        const val ACCESS_LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"
    }
}

private data class ReleaseInfo(
    val version: String,
    val htmlUrl: String,
)

private suspend fun fetchLatestRelease(): ReleaseInfo? = withContext(Dispatchers.IO) {
    runCatching {
        val json = java.net.URL("https://api.github.com/repos/guturner/longbox/releases/latest").readText()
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
