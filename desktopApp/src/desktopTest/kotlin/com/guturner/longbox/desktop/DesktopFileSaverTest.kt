package com.guturner.longbox.desktop

import com.guturner.longbox.presentation.debugging.constants.FileSaveResult
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Saving a debug dump (#155), wherever the user's answer to the save dialog says. */
class DesktopFileSaverTest {
    private val dir = Files.createTempDirectory("longbox-save").toFile()

    @AfterTest
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun testAFileIsSavedWhereTheUserPicks() = runTest {
        // Given
        val saver = DesktopFileSaver { File(dir, it) }

        // Then
        assertEquals(FileSaveResult.SAVED, saver.save("dump.zip", byteArrayOf(1, 2)))
        assertContentEquals(byteArrayOf(1, 2), File(dir, "dump.zip").readBytes())
    }

    @Test
    fun testBackingOutSavesNothingAndABadPlaceFails() = runTest {
        assertEquals(FileSaveResult.CANCELLED, DesktopFileSaver { null }.save("dump.zip", byteArrayOf(1)))
        assertEquals(FileSaveResult.FAILED, DesktopFileSaver { File(dir, "missing/$it") }.save("dump.zip", byteArrayOf(1)))
        assertEquals(emptyList(), dir.list().orEmpty().toList())
    }

    @Test
    fun testTheSaveDialogOffersTheFilesNameAndSaysWhatWasPicked() {
        // Given: a user who renames the file and picks another folder
        var offered: String? = null

        // When
        val picked = askWhereToSave("dump.zip") { dialog ->
            offered = dialog.file
            dialog.directory = dir.path
            dialog.file = "renamed.zip"
        }

        // Then
        assertEquals("dump.zip", offered)
        assertEquals(File(dir, "renamed.zip"), picked)
    }

    @Test
    fun testBackingOutOfTheSaveDialogPicksNothing() {
        // When: a dialog that was cancelled has no file
        val picked = askWhereToSave("dump.zip") { it.file = null }

        // Then
        assertNull(picked)
    }
}
