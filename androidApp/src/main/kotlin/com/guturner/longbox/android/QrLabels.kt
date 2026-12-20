package com.guturner.longbox.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.guturner.longbox.ui.QrLabelLayout
import com.guturner.longbox.ui.QrLabelOutput
import com.guturner.longbox.ui.QrLabelOutputKind
import com.guturner.longbox.ui.QrLabelOutputResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Draws [content] as a QR code [sizePx] across at error correction level H, with [logoBytes] and [centerText]
 * on a white panel in the middle, laid out by [QrLabelLayout] (FIX-79).
 */
internal fun drawQrLabel(
    content: String,
    sizePx: Int,
    logoBytes: ByteArray?,
    centerText: String?,
    textAbove: Boolean,
): Bitmap {
    val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.H)
    val bits = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
    val pixels = IntArray(sizePx * sizePx) { i -> if (bits[i % sizePx, i / sizePx]) Color.BLACK else Color.WHITE }
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    bmp.setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
    val logo = logoBytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
    if (logo == null && centerText == null) return bmp

    val textPaint = Paint().apply {
        color = Color.BLACK
        textAlign = Paint.Align.CENTER
        textSize = QrLabelLayout.fontSize(sizePx)
        isAntiAlias = true
        typeface = Typeface.DEFAULT_BOLD
    }
    val measured = textPaint.fontMetrics
    val layout = QrLabelLayout.of(
        sizePx = sizePx,
        hasLogo = logo != null,
        textWidth = centerText?.let { textPaint.measureText(it) },
        textHeight = centerText?.let { measured.descent - measured.ascent },
        textAbove = textAbove,
    )
    val canvas = Canvas(bmp)
    val panel = layout.panel
    canvas.drawRect(Rect(panel.left, panel.top, panel.right, panel.bottom), Paint().apply { color = Color.WHITE })
    layout.logo?.let { box ->
        canvas.drawBitmap(logo!!, null, Rect(box.left, box.top, box.right, box.bottom), Paint(Paint.FILTER_BITMAP_FLAG))
        logo.recycle()
    }
    layout.text?.let { box ->
        textPaint.textSize *= layout.textScale
        canvas.drawText(centerText!!, sizePx / 2f, box.top - textPaint.fontMetrics.ascent, textPaint)
    }
    return bmp
}

/**
 * Saves a QR label as a PNG wherever the user picks in Android's save dialog (FIX-79), which needs no storage
 * permission on any version Longbox supports. Construct it as a field of [activity], before the activity starts.
 */
internal class QrLabelSaver(private val activity: ComponentActivity) : QrLabelOutput {
    private var pending: CompletableDeferred<Uri?>? = null
    private val launcher = activity.registerForActivityResult(ActivityResultContracts.CreateDocument(PNG)) { uri ->
        pending?.complete(uri)
        pending = null
    }

    override val kind = QrLabelOutputKind.SAVE

    override suspend fun output(
        label: ImageBitmap,
        fileName: String,
    ): QrLabelOutputResult {
        pending?.complete(null)
        val picked = CompletableDeferred<Uri?>().also { pending = it }
        launcher.launch(fileName)
        val uri = picked.await() ?: return QrLabelOutputResult.CANCELLED
        return withContext(Dispatchers.IO) {
            runCatching {
                activity.contentResolver.openOutputStream(uri)!!.use { out ->
                    check(label.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, out))
                }
                QrLabelOutputResult.DONE
            }.getOrDefault(QrLabelOutputResult.FAILED)
        }
    }

    private companion object {
        const val PNG = "image/png"

        /** Ignored for PNG, which is lossless. */
        const val PNG_QUALITY = 100
    }
}
