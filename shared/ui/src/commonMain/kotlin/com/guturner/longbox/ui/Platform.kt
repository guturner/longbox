package com.guturner.longbox.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import com.guturner.longbox.ui.components.WindowControls

/** What each app shell provides that the shared UI can't do itself. */
interface PlatformServices {
    /** Runs the platform's Google sign-in and returns an ID token, or null if cancelled. */
    suspend fun requestGoogleIdToken(): String?

    /** Camera scanner, if this platform has one (Android). Calls [onDetected] for each barcode read. */
    val scanner: ScannerContent?

    /** Rewrites catalog image URLs; the web client routes them through the server's image proxy. */
    fun imageUrl(original: String): String = original

    /** True on platforms that can generate QR codes (Android, Desktop). False on Web. */
    val supportsQrCode: Boolean get() = false

    /**
     * Renders [content] as a QR code at [sizePx]×[sizePx] using Error Correction Level H.
     * If [logoBytes] is provided (PNG/WebP raw bytes), the logo is composited into the center
     * white area of the QR code. If [centerText] is also provided it is drawn below the logo
     * inside the same white area. Returns null on platforms without a QR generator (e.g. web).
     */
    fun generateQrCode(
        content: String,
        sizePx: Int,
        logoBytes: ByteArray? = null,
        centerText: String? = null,
    ): ImageBitmap? = null

    /** True on mobile (Android) where screen real estate is limited. Desktop/Web are false. */
    val isCompactLayout: Boolean get() = false

    /** Desktop only: open the app settings dialog. Null on mobile/web. */
    val onOpenSettings: (() -> Unit)? get() = null

    /** Desktop only: quit the application. Null on mobile/web. */
    val onQuit: (() -> Unit)? get() = null

    /**
     * Desktop only: the OS title bar is hidden and the app draws its own with these controls.
     * Null on mobile/web, which then show no window buttons at all.
     */
    val windowControls: WindowControls? get() = null
}

interface ScannerContent {
    @Composable
    fun Content(
        onDetected: (mainCode: String, addOn: String?) -> Boolean,
        onClose: () -> Unit,
    )
}

val LocalPlatform = staticCompositionLocalOf<PlatformServices> { error("PlatformServices not provided") }
