package com.guturner.longbox.e2e.journeys

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.debugging.entities.ClientEnvironment
import com.guturner.longbox.e2e.Longbox
import com.guturner.longbox.presentation.debugging.constants.FileSaveResult
import com.guturner.longbox.ui.FileSaver
import com.guturner.longbox.ui.LongboxApp
import com.guturner.longbox.ui.LongboxDeviceApp
import com.guturner.longbox.ui.PlatformServices
import com.guturner.longbox.ui.QrLabelOutput
import com.guturner.longbox.ui.QrLabelOutputKind
import com.guturner.longbox.ui.QrLabelOutputResult
import com.guturner.longbox.ui.ScannerContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

/**
 * The desktop app's platform: Google sign-in for one account, QR labels drawn with ZXing and "printed" into
 * [printed], and a camera only when given one ([scanner]), as on Android.
 */
class TestPlatform(
    /** The user's browser: given the page to sign in on, where it ends up. */
    private val browser: suspend (page: String) -> String,
    override val scanner: ScannerContent? = null,
    override val isCompactLayout: Boolean = false,
) : PlatformServices {
    val printed = mutableListOf<String>()

    /** The machines the app was about to reach for the first time. */
    val reached = mutableListOf<String>()

    override suspend fun openSignIn(pageFor: suspend (returnTo: String) -> String?): String? = pageFor(Longbox.SIGNED_IN)?.let { browser(it) }

    override suspend fun prepareToReach(host: String) {
        reached += host
    }

    override val supportsQrCode = true

    override fun generateQrCode(
        content: String,
        sizePx: Int,
        logoBytes: ByteArray?,
        centerText: String?,
        textAbove: Boolean,
    ): ImageBitmap {
        val bits = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
        val bitmap = ImageBitmap(sizePx, sizePx)
        val canvas = Canvas(bitmap)
        val black = Paint().apply { color = Color.Black }
        canvas.drawRect(0f, 0f, sizePx.toFloat(), sizePx.toFloat(), Paint().apply { color = Color.White })
        for (x in 0 until sizePx) for (y in 0 until sizePx) if (bits[x, y]) canvas.drawRect(x.toFloat(), y.toFloat(), x + 1f, y + 1f, black)
        return bitmap
    }

    override val qrLabelOutput = object : QrLabelOutput {
        override val kind = QrLabelOutputKind.PRINT

        override suspend fun output(
            label: ImageBitmap,
            fileName: String,
        ): QrLabelOutputResult {
            printed += fileName
            return QrLabelOutputResult.DONE
        }
    }

    /** Files saved to the device, by name. */
    val saved = mutableMapOf<String, ByteArray>()

    override val fileSaver = FileSaver { fileName, bytes ->
        saved[fileName] = bytes
        FileSaveResult.SAVED
    }

    override val environment = ClientEnvironment(platform = "Test", appVersion = "1.0.0")
}

/**
 * Runs [journey] on the whole app, [LongboxApp] as a platform shell shows it, on a device signed in to nothing yet
 * and talking to [Longbox]'s real server. Use it within [Longbox.serve], so the server answers on its own threads.
 */
@OptIn(ExperimentalTestApi::class)
fun Longbox.app(
    platform: PlatformServices = platformOf(Longbox.OWNER),
    /** The container whose QR label was scanned to open the app, if one was. */
    scannedLabel: ContainerId? = null,
    journey: ComposeUiTest.() -> Unit,
) {
    val (graph, network) = appGraphDevice()
    show(network, journey) {
        var pending by remember { mutableStateOf(scannedLabel?.value) }
        LongboxApp(graph, platform, pendingContainerId = pending, onContainerNavConsumed = { pending = null })
    }
}

/** The app as it is on a device it was just installed on, as [app] runs one that already has a server (FIX-103). */
@OptIn(ExperimentalTestApi::class)
fun Longbox.freshlyInstalledApp(
    platform: PlatformServices = platformOf(Longbox.OWNER),
    journey: ComposeUiTest.() -> Unit,
) {
    val device = freshInstall()
    show(network = null, journey) { LongboxDeviceApp(device, platform) }
}

/** A device whose user signs in as [account], in a browser that reaches this Longbox. */
fun Longbox.platformOf(
    account: String,
    scanner: ScannerContent? = null,
    isCompactLayout: Boolean = false,
) = TestPlatform({ page -> browse(page, account) }, scanner, isCompactLayout)

@OptIn(ExperimentalTestApi::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
private fun show(
    network: Longbox.Network?,
    journey: ComposeUiTest.() -> Unit,
    content: @Composable () -> Unit,
) {
    // On the desktop, Main is Swing's thread, and the screens, view models and Navigation all run on it; here it's
    // JourneyMainDispatcher. Not a test dispatcher: Compose's test clock would drive its virtual time, and the apps'
    // HTTP timeouts would fire at once.
    JourneyMainDispatcher.start()
    Dispatchers.setMain(JourneyMainDispatcher)
    try {
        // A tall desktop window, so a whole comic page fits without scrolling (as on a portrait monitor).
        runDesktopComposeUiTest(width = 1280, height = 2400) {
            val viewModels = ViewModelStore()
            // A shown, focused window, as Compose's desktop Window gives the app: Navigation moves screens through it.
            val window = object : LifecycleOwner {
                val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
                override val lifecycle: Lifecycle get() = registry
            }
            setContent {
                CompositionLocalProvider(
                    LocalLifecycleOwner provides window,
                    LocalViewModelStoreOwner provides object : ViewModelStoreOwner {
                        override val viewModelStore = viewModels
                    },
                ) {
                    content()
                }
            }
            val test = Thread.currentThread().stackTrace.map { it.methodName }.lastOrNull { it.startsWith("test") } ?: "journey"
            try {
                journey()
            } catch (e: Throwable) {
                runCatching { dump("fail-$test") }
                runCatching {
                    val log = com.guturner.longbox.domain.logging.entities.AppLogger.logEntryFlow.value.takeLast(40).joinToString("\n") {
                        "${it.logLevel} ${it.tag}: ${it.message}"
                    }
                    java.io.File("/tmp/longbox-traffic-$test.txt").writeText(network?.traffic.orEmpty().joinToString("\n") + "\n--- app log\n" + log)
                }
                throw e
            }
            viewModels.clear()
        }
    } finally {
        Dispatchers.resetMain()
    }
}

/** Waits until [condition] holds, running the app's work for Main meanwhile. */
@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.waitUntilTrue(
    timeoutMillis: Long,
    condition: () -> Boolean,
) = waitUntil(timeoutMillis = timeoutMillis) {
    JourneyMainDispatcher.runPending()
    condition()
}

/** Waits for the server and the app's background work, which the test clock doesn't track, to show [text]. */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.waitForText(
    text: String,
    substring: Boolean = false,
    timeoutMillis: Long = 30_000,
): SemanticsNodeInteraction {
    waitUntilTrue(timeoutMillis) { onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty() }
    return onAllNodes(hasText(text, substring = substring))[0]
}

@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.waitForDescription(
    text: String,
    substring: Boolean = false,
    timeoutMillis: Long = 30_000,
): SemanticsNodeInteraction {
    waitUntilTrue(timeoutMillis) { onAllNodes(hasContentDescription(text, substring = substring)).fetchSemanticsNodes().isNotEmpty() }
    return onAllNodes(hasContentDescription(text, substring = substring))[0]
}

@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.dump(tag: String) = java.io.File("/tmp/longbox-ui-$tag.txt").writeText(onAllNodes(isRoot()).printToString(maxDepth = 60))

/** Presses Escape in the topmost window or popup, closing a menu or dialog the way a keyboard user does. */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.pressEscape() {
    val roots = onAllNodes(isRoot())
    roots[roots.fetchSemanticsNodes().size - 1].performKeyInput { pressKey(Key.Escape) }
    waitForIdle()
}

/** Clicks the first thing showing [text], once it shows. */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.click(
    text: String,
    substring: Boolean = false,
) {
    waitForText(text, substring).revealed().performClick()
    waitForIdle()
}

/** Scrolls whatever list or dialog holds this into view, if it scrolls, so a click lands on it. */
fun SemanticsNodeInteraction.revealed(): SemanticsNodeInteraction = apply { runCatching { performScrollTo() } }

/** Clicks the first thing described as [description], once it shows. */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.clickDescribed(
    description: String,
    substring: Boolean = false,
) {
    waitForDescription(description, substring).revealed().performClick()
    waitForIdle()
}

/** Waits until nothing shows [text]. */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.waitForNoText(
    text: String,
    substring: Boolean = false,
    timeoutMillis: Long = 30_000,
) = waitUntilTrue(timeoutMillis) { onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isEmpty() }

/** Waits until nothing is described as [description]. */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.waitForNoDescription(
    description: String,
    timeoutMillis: Long = 30_000,
) = waitUntilTrue(timeoutMillis) { onAllNodes(hasContentDescription(description)).fetchSemanticsNodes().isEmpty() }

/** Signs in on the sign-in screen, and waits for the shelf. */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.signIn() {
    click("Sign in with Google")
    waitForDescription("Add container")
}

/** [com.guturner.longbox.e2e.eventually], from a journey's thread. */
fun <T : Any> eventuallyNow(block: suspend () -> T?): T = runBlocking {
    com.guturner.longbox.e2e.eventually {
        JourneyMainDispatcher.runPending()
        block()
    }
}

/** Types [text] into the field of the dialog on top: the last text field showing, past the shelf's own search. */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.typeInDialog(
    text: String,
    clear: Boolean = false,
) {
    val fields = onAllNodes(androidx.compose.ui.test.hasSetTextAction())
    val field = fields[fields.fetchSemanticsNodes().size - 1]
    if (clear) field.performTextClearance()
    field.performTextInput(text)
    waitForIdle()
}

/** Clicks the last thing showing [text]: the one in the dialog or menu on top, when the screen behind shows it too. */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.clickTopmost(text: String) {
    waitForText(text)
    val matches = onAllNodes(hasText(text))
    matches[matches.fetchSemanticsNodes().size - 1].revealed().performClick()
    waitForIdle()
}

/**
 * A phone camera, for the scanning screens: it shows a "Read barcode" button, and pressing it reads [nextBarcode]
 * (12 digits and the add-on after them), as the real camera does once a barcode is steady in view.
 */
class FakeCamera : ScannerContent {
    @Volatile
    var nextBarcode: String = ""

    /** Whether the screen took each barcode read. */
    val taken = mutableListOf<Boolean>()

    @androidx.compose.runtime.Composable
    override fun Content(
        format: com.guturner.longbox.domain.scanning.constants.ComicBookBarcodeFormat,
        onDetected: (mainCode: String, addOn: String?) -> Boolean,
        onClose: () -> Unit,
    ) {
        androidx.compose.foundation.layout.Column {
            androidx.compose.material3.Button(onClick = { taken += onDetected(nextBarcode.take(12), nextBarcode.drop(12).ifEmpty { null }) }) {
                androidx.compose.material3.Text("Read barcode")
            }
            androidx.compose.material3.TextButton(onClick = onClose) { androidx.compose.material3.Text("Close camera") }
        }
    }
}

/** Points [camera] at [barcode] and reads it. */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.read(
    camera: FakeCamera,
    barcode: String,
) {
    camera.nextBarcode = barcode
    click("Read barcode")
}
