package com.guturner.longbox.desktop

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toAwtImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.guturner.longbox.ui.QrLabelLayout
import com.guturner.longbox.ui.QrLabelOutput
import com.guturner.longbox.ui.QrLabelOutputKind
import com.guturner.longbox.ui.QrLabelOutputResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.Color
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.Image
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.awt.print.PageFormat
import java.awt.print.Printable
import java.awt.print.PrinterException
import java.awt.print.PrinterJob
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO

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
): BufferedImage {
    val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.H)
    val bits = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
    val img = BufferedImage(sizePx, sizePx, BufferedImage.TYPE_INT_RGB)
    for (x in 0 until sizePx) {
        for (y in 0 until sizePx) {
            img.setRGB(x, y, if (bits[x, y]) Color.BLACK.rgb else Color.WHITE.rgb)
        }
    }
    val logo = logoBytes?.let { ImageIO.read(ByteArrayInputStream(it)) }
    if (logo == null && centerText == null) return img

    val g = img.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
    g.font = Font(Font.SANS_SERIF, Font.BOLD, QrLabelLayout.fontSize(sizePx).toInt())
    val measured = g.fontMetrics
    val layout = QrLabelLayout.of(
        sizePx = sizePx,
        hasLogo = logo != null,
        textWidth = centerText?.let { measured.stringWidth(it).toFloat() },
        textHeight = centerText?.let { measured.height.toFloat() },
        textAbove = textAbove,
    )
    g.color = Color.WHITE
    layout.panel.let { g.fillRect(it.left, it.top, it.width, it.height) }
    layout.logo?.let { g.drawImage(logo, it.left, it.top, it.width, it.height, null) }
    layout.text?.let { box ->
        g.font = g.font.deriveFont(g.font.size2D * layout.textScale)
        val fm = g.fontMetrics
        g.color = Color.BLACK
        g.drawString(centerText!!, (img.width - fm.stringWidth(centerText)) / 2, box.top + fm.ascent)
    }
    g.dispose()
    return img
}

/** Prints a QR label on a printer the user picks in the system print dialog (FIX-79). */
internal object QrLabelPrinter : QrLabelOutput {
    /** How big the label prints, in points (1/72 inch): 2 inches square, or the page's printable width if less. */
    private const val LABEL_POINTS = 144.0

    override val kind = QrLabelOutputKind.PRINT

    override suspend fun output(
        label: ImageBitmap,
        fileName: String,
    ): QrLabelOutputResult = withContext(Dispatchers.IO) { print(PrinterJob.getPrinterJob(), label.toAwtImage(), fileName) }

    /** Asks the user for a printer and prints [label] on [job], named for [fileName]. */
    internal fun print(
        job: PrinterJob,
        label: Image,
        fileName: String,
    ): QrLabelOutputResult {
        job.jobName = fileName.removeSuffix(".png")
        job.setPrintable(LabelPrintable(label))
        return try {
            if (!job.printDialog()) return QrLabelOutputResult.CANCELLED
            job.print()
            QrLabelOutputResult.DONE
        } catch (_: PrinterException) {
            QrLabelOutputResult.FAILED
        }
    }

    /** One page with the label in its top left corner, inside the printable area. */
    internal class LabelPrintable(private val label: Image) : Printable {
        override fun print(
            graphics: Graphics,
            pageFormat: PageFormat,
            pageIndex: Int,
        ): Int {
            if (pageIndex > 0) return Printable.NO_SUCH_PAGE
            val size = minOf(LABEL_POINTS, pageFormat.imageableWidth, pageFormat.imageableHeight).toInt()
            val g = graphics as Graphics2D
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            g.drawImage(label, pageFormat.imageableX.toInt(), pageFormat.imageableY.toInt(), size, size, null)
            return Printable.PAGE_EXISTS
        }
    }
}
