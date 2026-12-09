package com.guturner.longbox.android

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialException
import androidx.lifecycle.lifecycleScope
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.guturner.longbox.ui.LongboxApp
import com.guturner.longbox.ui.PlatformServices
import com.guturner.longbox.ui.ScannerContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private val app get() = application as LongboxApplication
    private var updateCheckDone = false

    // Holds a pending deep-link container UUID (longbox://containers/{uuid}) so it survives recomposition.
    private val pendingContainerId = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // One request for everything, since Android shows only one permission prompt at a time.
        val needed = buildList {
            // The pending scans status bar icon (FEAT-39) needs this grant from Android 13.
            if (android.os.Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                add(android.Manifest.permission.POST_NOTIFICATIONS)
            }
            // Local network access permissions required to reach LAN IPs in debug.
            // Production builds connect via Tailscale/internet and don't need these.
            if (BuildConfig.DEBUG) {
                if (android.os.Build.VERSION.SDK_INT >= 31 &&
                    checkSelfPermission(android.Manifest.permission.NEARBY_WIFI_DEVICES) != android.content.pm.PackageManager.PERMISSION_GRANTED
                ) {
                    add(android.Manifest.permission.NEARBY_WIFI_DEVICES)
                }
                if (checkSelfPermission("android.permission.ACCESS_LOCAL_NETWORK") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    add("android.permission.ACCESS_LOCAL_NETWORK")
                }
            }
        }
        if (needed.isNotEmpty()) requestPermissions(needed.toTypedArray(), 0)
        pendingContainerId.value = extractContainerId(intent)
        val platform = object : PlatformServices {
            override suspend fun requestGoogleIdToken(): String? = signInWithGoogle()
            override val scanner: ScannerContent = CameraBarcodeScanner
            override val isCompactLayout: Boolean = true
            override val supportsQrCode: Boolean = true
            override fun generateQrCode(
                content: String,
                sizePx: Int,
                logoBytes: ByteArray?,
                centerText: String?,
            ): ImageBitmap? = runCatching {
                val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.H)
                val bits = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
                val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
                for (x in 0 until sizePx) {
                    for (y in 0 until sizePx) {
                        bmp.setPixel(x, y, if (bits[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
                    }
                }
                if (logoBytes != null || centerText != null) {
                    val canvas = android.graphics.Canvas(bmp)
                    val whitePaint = android.graphics.Paint().apply { color = android.graphics.Color.WHITE }
                    val textPaint = android.graphics.Paint().apply {
                        color = android.graphics.Color.BLACK
                        textAlign = android.graphics.Paint.Align.CENTER
                        textSize = sizePx * 0.052f
                        isAntiAlias = true
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                    }
                    val logoSize = (sizePx * 0.18f).toInt()
                    val padding = (sizePx * 0.03f).toInt()
                    val fm = textPaint.fontMetrics
                    val textLineH = if (centerText != null) (fm.descent - fm.ascent).toInt() else 0
                    val padW = logoSize + padding * 2
                    val padH = logoSize + padding * 2 + (if (centerText != null) padding + textLineH else 0)
                    val padLeft = (sizePx - padW) / 2f
                    val padTop = (sizePx - padH) / 2f
                    canvas.drawRect(padLeft, padTop, padLeft + padW, padTop + padH, whitePaint)
                    if (logoBytes != null) {
                        val logoBmp = android.graphics.BitmapFactory.decodeByteArray(logoBytes, 0, logoBytes.size)
                        if (logoBmp != null) {
                            val scaled = Bitmap.createScaledBitmap(logoBmp, logoSize, logoSize, true)
                            canvas.drawBitmap(scaled, (sizePx - logoSize) / 2f, padTop + padding, null)
                            scaled.recycle()
                            logoBmp.recycle()
                        }
                    }
                    if (centerText != null) {
                        val textBaseline = padTop + padding + logoSize + padding - fm.ascent
                        canvas.drawText(centerText, sizePx / 2f, textBaseline, textPaint)
                    }
                }
                bmp.asImageBitmap()
            }.getOrNull()
        }
        setContent {
            LongboxApp(
                app.graph,
                platform,
                pendingContainerId = pendingContainerId.value,
                onContainerNavConsumed = { pendingContainerId.value = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingContainerId.value = extractContainerId(intent)
    }

    private fun extractContainerId(intent: Intent?): String? = intent?.data?.takeIf { it.scheme == "longbox" && it.host == "containers" }?.lastPathSegment

    override fun onResume() {
        super.onResume()
        // Walking in the front door is the usual "back online" moment: try to drain the outbox.
        lifecycleScope.launch { app.graph.syncRepository.syncNow() }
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

    /**
     * Sign in with Google through Credential Manager. The ID token's audience is the *web* client id,
     * which the server lists in GOOGLE_CLIENT_IDS.
     */
    private suspend fun signInWithGoogle(): String? {
        val option = GetGoogleIdOption.Builder()
            .setServerClientId(BuildConfig.GOOGLE_WEB_CLIENT_ID)
            .setFilterByAuthorizedAccounts(false)
            .build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        return try {
            val credential = CredentialManager.create(this).getCredential(this, request).credential
            if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                GoogleIdTokenCredential.createFrom(credential.data).idToken
            } else {
                null
            }
        } catch (e: GetCredentialException) {
            null
        }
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
