package com.guturner.longbox.desktop

import com.guturner.longbox.presentation.debugging.constants.FileSaveResult
import com.guturner.longbox.ui.FileSaver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.io.IOException

/** Saves a file where the user picks in the system's save dialog (#155), which [choose] shows. */
internal class DesktopFileSaver(private val choose: (fileName: String) -> File? = { askWhereToSave(it) }) : FileSaver {
    override suspend fun save(
        fileName: String,
        bytes: ByteArray,
    ): FileSaveResult = withContext(Dispatchers.IO) {
        val file = choose(fileName) ?: return@withContext FileSaveResult.CANCELLED
        try {
            file.writeBytes(bytes)
            FileSaveResult.SAVED
        } catch (_: IOException) {
            FileSaveResult.FAILED
        }
    }
}

/** Opens at the Downloads folder; null when the user backs out. [show] shows the dialog until they're done with it. */
internal fun askWhereToSave(
    fileName: String,
    show: (FileDialog) -> Unit = { it.isVisible = true },
): File? {
    val dialog = FileDialog(null as Frame?, "Save debug dump", FileDialog.SAVE).apply {
        File(System.getProperty("user.home"), "Downloads").takeIf { it.isDirectory }?.let { directory = it.path }
        file = fileName
    }
    show(dialog)
    return dialog.file?.let { File(dialog.directory, it) }
}
