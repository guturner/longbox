package com.guturner.longbox.ui

import kotlin.math.max
import kotlin.math.roundToInt

/** A box in a QR label image, in pixels. */
data class QrLabelBox(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
) {
    val right: Int get() = left + width
    val bottom: Int get() = top + height
}

/**
 * Where the logo and text of a container's QR label go, and the white panel cleared behind them (FIX-79). Worked
 * out here so Android and desktop draw the same label; each platform only measures and paints.
 *
 * The panel is sized to its contents with [padding] on every side, so text wider than the logo widens the panel
 * instead of running into the QR code's modules. Text wider than [maxTextWidth] is shrunk by [textScale] to fit,
 * which keeps the panel small enough for error correction level H to read past.
 */
data class QrLabelLayout(
    val panel: QrLabelBox,
    /** Null when the label has no logo. */
    val logo: QrLabelBox?,
    /** Null when the label has no text. The text is centered in this box, its top on the box's top. */
    val text: QrLabelBox?,
    /** What to scale the font by, from the size the text was measured at: 1 unless it had to shrink to fit. */
    val textScale: Float,
    val padding: Int,
) {
    companion object {
        /** The logo's size, as a share of the label's. */
        const val LOGO_SHARE = 0.18f

        /** The font size to measure text at, as a share of the label's size. */
        const val FONT_SHARE = 0.052f

        /** Space kept clear around the logo and text, and between them, as a share of the label's size. */
        const val PADDING_SHARE = 0.03f

        /** The widest the text may be, as a share of the label's size. */
        const val MAX_TEXT_SHARE = 0.28f

        /** The size to measure label text at, for a label [sizePx] across. */
        fun fontSize(sizePx: Int): Float = sizePx * FONT_SHARE

        fun maxTextWidth(sizePx: Int): Int = (sizePx * MAX_TEXT_SHARE).roundToInt()

        /**
         * Lays out a label [sizePx] across. [textWidth] and [textHeight] are the text as measured at [fontSize]
         * (its line height, ascent to descent), or null for no text. [textAbove] puts the text over the logo.
         */
        fun of(
            sizePx: Int,
            hasLogo: Boolean,
            textWidth: Float? = null,
            textHeight: Float? = null,
            textAbove: Boolean = false,
        ): QrLabelLayout {
            val padding = (sizePx * PADDING_SHARE).roundToInt()
            val logoSize = if (hasLogo) (sizePx * LOGO_SHARE).roundToInt() else 0
            val hasText = textWidth != null && textHeight != null && textWidth > 0f
            val maxWidth = maxTextWidth(sizePx)
            val scale = if (hasText && textWidth!! > maxWidth) maxWidth / textWidth else 1f
            val textW = if (hasText) (textWidth!! * scale).roundToInt() else 0
            val textH = if (hasText) (textHeight!! * scale).roundToInt() else 0

            val contentWidth = max(logoSize, textW)
            val gap = if (hasLogo && hasText) padding else 0
            val panelWidth = contentWidth + padding * 2
            val panelHeight = logoSize + gap + textH + padding * 2
            val panel = QrLabelBox((sizePx - panelWidth) / 2, (sizePx - panelHeight) / 2, panelWidth, panelHeight)

            val firstTop = panel.top + padding
            val logoTop = if (textAbove && hasText) firstTop + textH + gap else firstTop
            val textTop = if (textAbove || !hasLogo) firstTop else firstTop + logoSize + gap
            return QrLabelLayout(
                panel = panel,
                logo = if (hasLogo) QrLabelBox((sizePx - logoSize) / 2, logoTop, logoSize, logoSize) else null,
                text = if (hasText) QrLabelBox((sizePx - textW) / 2, textTop, textW, textH) else null,
                textScale = scale,
                padding = padding,
            )
        }
    }
}

/** A file name for [containerName]'s label, safe on every platform: "longbox-label-court-of-owls.png". */
fun qrLabelFileName(containerName: String): String {
    val slug = containerName.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(MAX_FILE_SLUG)
    return if (slug.isEmpty()) "longbox-label.png" else "longbox-label-$slug.png"
}

private const val MAX_FILE_SLUG = 60
