package com.guturner.longbox.android

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asImageBitmap
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.guturner.longbox.ui.QrLabelOutputKind
import com.guturner.longbox.ui.QrLabelOutputResult
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Box labels drawn and saved on Android (FIX-79), and the app's own files (MASVS-STORAGE), on Android's own APIs. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AndroidQrLabelsAndStorageTest {
    private val dir: File = createTempDirectory("longbox-android").toFile()

    @AfterTest
    fun tearDown() {
        dir.deleteRecursively()
    }

    /** The app's activity, with the saver registered as it is in onCreate, then shown (results only arrive once started). */
    private fun savingActivity(): Pair<ComponentActivity, QrLabelSaver> {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).create()
        val saver = QrLabelSaver(controller.get())
        controller.start().resume()
        return controller.get() to saver
    }

    /** What a phone camera would read off [label]. */
    private fun scan(label: Bitmap): String {
        val pixels = IntArray(label.width * label.height).also { label.getPixels(it, 0, label.width, 0, 0, label.width, label.height) }
        return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(label.width, label.height, pixels)))).text
    }

    private fun logo(): ByteArray {
        val bitmap = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    @Test
    fun testAPlainLabelIsAQrCodeOfTheBox() {
        // When
        val label = drawQrLabel(BOX_LINK, 400, logoBytes = null, centerText = null, textAbove = false)

        // Then
        assertEquals(400, label.width)
        assertEquals(BOX_LINK, scan(label))
    }

    @Test
    fun testALabelWithALogoAndTextStillScans() {
        // When: a logo and text on a white panel in the middle, which error correction level H reads through
        val below = drawQrLabel(BOX_LINK, 400, logo(), "Bat-books", textAbove = false)
        val above = drawQrLabel(BOX_LINK, 400, logo(), "Bat-books", textAbove = true)

        // Then: the logo's red is in the middle, and both still scan
        val middle = below.getPixel(200, 200)
        assertTrue(Color.red(middle) > 200 && Color.green(middle) < 60, "middle was ${Integer.toHexString(middle)}")
        assertEquals(BOX_LINK, scan(below))
        assertEquals(BOX_LINK, scan(above))
    }

    @Test
    fun testALabelWithOnlyTextHasAWhitePanel() {
        // When
        val label = drawQrLabel(BOX_LINK, 400, logoBytes = null, centerText = "DC", textAbove = false)

        // Then
        assertEquals(BOX_LINK, scan(label))
    }

    @Test
    fun testALabelIsSavedAsAPngWhereTheUserPicks() = runBlocking {
        // Given: the save dialog the user picks a file in
        val (activity, saver) = savingActivity()
        val target = File(dir, "Long Box 1.png")
        val label = drawQrLabel(BOX_LINK, 200, null, null, false).asImageBitmap()

        // When
        val saving = async(start = CoroutineStart.UNDISPATCHED) { saver.output(label, "Long Box 1.png") }
        yield()
        val dialog = shadowOf(activity).nextStartedActivityForResult
        shadowOf(activity).receiveResult(dialog.intent, Activity.RESULT_OK, Intent().setData(Uri.fromFile(target)))

        // Then
        assertEquals(QrLabelOutputKind.SAVE, saver.kind)
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, dialog.intent.action)
        assertEquals("Long Box 1.png", dialog.intent.getStringExtra(Intent.EXTRA_TITLE))
        assertEquals(QrLabelOutputResult.DONE, saving.await())
        assertEquals(listOf(0x89, 'P'.code, 'N'.code, 'G'.code), target.readBytes().take(4).map { it.toInt() and 0xFF })
    }

    @Test
    fun testBackingOutOfTheSaveDialogSavesNothing() = runBlocking {
        // Given
        val (activity, saver) = savingActivity()
        val label = drawQrLabel(BOX_LINK, 200, null, null, false).asImageBitmap()

        // When
        val saving = async(start = CoroutineStart.UNDISPATCHED) { saver.output(label, "Long Box 1.png") }
        yield()
        val dialog = shadowOf(activity).nextStartedActivityForResult
        shadowOf(activity).receiveResult(dialog.intent, Activity.RESULT_CANCELED, null)

        // Then
        assertEquals(QrLabelOutputResult.CANCELLED, saving.await())
    }

    @Test
    fun testAPlaceThatCannotBeWrittenIsAFailedSave() = runBlocking {
        // Given: the user picks somewhere that can't be written
        val (activity, saver) = savingActivity()
        val label = drawQrLabel(BOX_LINK, 200, null, null, false).asImageBitmap()

        // When
        val saving = async(start = CoroutineStart.UNDISPATCHED) { saver.output(label, "Long Box 1.png") }
        yield()
        val dialog = shadowOf(activity).nextStartedActivityForResult
        shadowOf(activity).receiveResult(dialog.intent, Activity.RESULT_OK, Intent().setData(Uri.fromFile(File(dir, "missing/folder/label.png"))))

        // Then
        assertEquals(QrLabelOutputResult.FAILED, saving.await())
    }

    @Test
    fun testTheFileStoreReadsBackWhatItWroteAndForgetsWhatItDeleted() = runBlocking {
        // Given
        val store = FileKeyValueStore(File(dir, "store"))

        // When
        store.write("outbox", """{"changes":[]}""")
        store.write("outbox", """{"changes":[1]}""")
        val written = store.read("outbox")
        store.delete("outbox")

        // Then
        assertEquals("""{"changes":[1]}""", written)
        assertNull(store.read("outbox"))
        assertNull(store.read("never-written"))
    }

    private companion object {
        /** What a box's label links to, as the shelf writes it. */
        const val BOX_LINK = "longbox://containers/3f2b8c1e-9d4a-4c6b-8e2f-5a7d9c0b1e34"
    }
}
