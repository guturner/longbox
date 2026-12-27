package com.guturner.longbox.android

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.guturner.longbox.presentation.debugging.constants.FileSaveResult
import com.guturner.longbox.ui.FileSaver
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Saves a .zip wherever the user picks in Android's save dialog (#155), which needs no storage permission. Construct
 * it as a field of [activity], before the activity starts.
 */
internal class ZipFileSaver(private val activity: ComponentActivity) : FileSaver {
    private var pending: CompletableDeferred<Uri?>? = null
    private val launcher = activity.registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        pending?.complete(uri)
        pending = null
    }

    override suspend fun save(
        fileName: String,
        bytes: ByteArray,
    ): FileSaveResult {
        pending?.complete(null)
        val picked = CompletableDeferred<Uri?>().also { pending = it }
        launcher.launch(fileName)
        val uri = picked.await() ?: return FileSaveResult.CANCELLED
        return withContext(Dispatchers.IO) {
            runCatching {
                activity.contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
                FileSaveResult.SAVED
            }.getOrDefault(FileSaveResult.FAILED)
        }
    }
}
