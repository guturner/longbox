package com.guturner.longbox.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import com.guturner.longbox.domain.debugging.entities.ClientEnvironment
import com.guturner.longbox.domain.scanning.constants.ComicBookBarcodeFormat
import com.guturner.longbox.presentation.debugging.constants.FileSaveResult
import com.guturner.longbox.ui.components.WindowControls

/** What each app shell provides that the shared UI can't do itself. */
interface PlatformServices {
    /**
     * Has the user sign in, on a page in their browser (FIX-103). [pageFor] makes that page, given the address to send the
     * browser back to; null means there's none, and it's been said why.
     *
     * Returns the address the browser came back to, or null when it didn't. Null too where the browser coming back opens
     * the app by itself (Android, web): the shell then gives the address to [LongboxApp].
     */
    suspend fun openSignIn(pageFor: suspend (returnTo: String) -> String?): String?

    /** Asks for whatever this platform wants before the app may reach [host], such as Android's home network permission. */
    suspend fun prepareToReach(host: String) = Unit

    /** Camera scanner, if this platform has one (Android). Calls [onDetected] for each barcode read. */
    val scanner: ScannerContent?

    /** Rewrites catalog image URLs; the web client routes them through the server's image proxy. */
    fun imageUrl(original: String): String = original

    /** True on platforms that can generate QR codes (Android, Desktop). False on Web. */
    val supportsQrCode: Boolean get() = false

    /**
     * Renders [content] as a QR code at [sizePx]×[sizePx] using Error Correction Level H.
     * If [logoBytes] is provided (PNG/WebP raw bytes), the logo is composited into a white panel in the
     * center of the QR code. If [centerText] is also provided it is drawn below the logo, or above it when
     * [textAbove], in the same panel, laid out by [QrLabelLayout] so it never touches the code (FIX-79).
     * Returns null on platforms without a QR generator (e.g. web).
     */
    fun generateQrCode(
        content: String,
        sizePx: Int,
        logoBytes: ByteArray? = null,
        centerText: String? = null,
        textAbove: Boolean = false,
    ): ImageBitmap? = null

    /** How this platform hands off a container's QR label: saved (Android) or printed (desktop). Null on web. */
    val qrLabelOutput: QrLabelOutput? get() = null

    /** Saves a file wherever this platform keeps the user's files (#155). Null where it can't. */
    val fileSaver: FileSaver? get() = null

    /** What this app runs on, for debug dumps (#155). */
    val environment: ClientEnvironment get() = ClientEnvironment()

    /** True on mobile (Android) where screen real estate is limited. Desktop/Web are false. */
    val isCompactLayout: Boolean get() = false

    /**
     * Desktop only: the OS title bar is hidden and the app draws its own with these controls.
     * Null on mobile/web, which then show no window buttons at all.
     */
    val windowControls: WindowControls? get() = null
}

/** Hands a container's QR label off the screen (FIX-79). */
interface QrLabelOutput {
    val kind: QrLabelOutputKind

    /** Saves or prints [label], named [fileName] where the platform asks for a name. */
    suspend fun output(
        label: ImageBitmap,
        fileName: String,
    ): QrLabelOutputResult
}

enum class QrLabelOutputKind {
    /** Saved as an image wherever the user picks (Android). */
    SAVE,

    /** Sent to a printer the user picks (desktop). */
    PRINT,
}

enum class QrLabelOutputResult {
    DONE,

    /** The user backed out of the save or print dialog. */
    CANCELLED,
    FAILED,
}

/** Saves a file to the device (#155). */
fun interface FileSaver {
    /** Saves [bytes] as [fileName], or whatever and wherever the user picks where the platform asks. */
    suspend fun save(
        fileName: String,
        bytes: ByteArray,
    ): FileSaveResult
}

interface ScannerContent {
    /** The camera, waiting for a barcode in [format] (FIX-101); [onDetected] gets each one it reads. */
    @Composable
    fun Content(
        format: ComicBookBarcodeFormat,
        onDetected: (mainCode: String, addOn: String?) -> Boolean,
        onClose: () -> Unit,
    )
}

val LocalPlatform = staticCompositionLocalOf<PlatformServices> { error("PlatformServices not provided") }
