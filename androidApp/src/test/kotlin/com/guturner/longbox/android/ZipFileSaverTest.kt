package com.guturner.longbox.android

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import com.guturner.longbox.presentation.debugging.constants.FileSaveResult
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/** Saving a debug dump through Android's save dialog (#155). */
@RunWith(RobolectricTestRunner::class)
class ZipFileSaverTest {
    private val dir = Files.createTempDirectory("longbox-save").toFile()

    @AfterTest
    fun tearDown() {
        dir.deleteRecursively()
    }

    /** Saves a file, with the user answering the save dialog with [target], or backing out when it's null. */
    private fun save(target: File?): Pair<FileSaveResult, Intent> = runBlocking {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).create()
        val saver = ZipFileSaver(controller.get())
        controller.start().resume()
        val saving = async(start = CoroutineStart.UNDISPATCHED) { saver.save("dump.zip", byteArrayOf(1, 2)) }
        yield()
        val activity = shadowOf(controller.get())
        val dialog = activity.nextStartedActivityForResult
        val answer = target?.let { Intent().setData(Uri.fromFile(it)) }
        activity.receiveResult(dialog.intent, if (answer == null) Activity.RESULT_CANCELED else Activity.RESULT_OK, answer)
        saving.await() to dialog.intent
    }

    @Test
    fun testAZipIsSavedWhereTheUserPicks() {
        // Given
        val target = File(dir, "dump.zip")

        // When
        val (result, dialog) = save(target)

        // Then
        assertEquals(FileSaveResult.SAVED, result)
        assertEquals("application/zip", dialog.type)
        assertEquals("dump.zip", dialog.getStringExtra(Intent.EXTRA_TITLE))
        assertContentEquals(byteArrayOf(1, 2), target.readBytes())
    }

    @Test
    fun testBackingOutSavesNothingAndABadPlaceFails() {
        assertEquals(FileSaveResult.CANCELLED, save(null).first)
        assertEquals(FileSaveResult.FAILED, save(File(dir, "missing/folder/dump.zip")).first)
    }
}
