package com.guturner.longbox.android

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val HintSeeking = Color(0xFFE53935)
private val HintFound = Color(0xFF43A047)

// Both hints are laid out in barcode modules (the narrowest bar), then scaled to the width they're given.

/** Room each side of the UPC for the number-system and check digits, printed outside the bars. */
private const val UPC_SIDE_MODULES = 7
private const val MAIN_COLUMNS = UPC_SIDE_MODULES + BarcodeHintArt.UPC_MODULES + UPC_SIDE_MODULES

/** The bars' visible height: the hints are cut off where they meet the scan window. */
private const val BAR_ROWS = 15
private const val LONG_BAR_EXTRA_ROWS = 5
private const val DIGIT_GAP_ROWS = 1
private const val DIGIT_ROWS = 9

/** Space between the main hint's digits and its bottom edge. */
private const val DIGIT_MARGIN_ROWS = 2

private const val MAIN_ROWS = BAR_ROWS + DIGIT_GAP_ROWS + DIGIT_ROWS
private const val ADD_ON_ROWS = DIGIT_ROWS + DIGIT_GAP_ROWS + BAR_ROWS

/** Share of the scan window's width each hint spans, about as much as each half of a comic barcode. */
internal const val MAIN_CODE_HINT_SHARE = 0.72f
internal const val ADD_ON_HINT_SHARE = 0.23f

/** How tall the main hint is when drawn [width] wide. */
internal fun mainCodeHintHeight(width: Dp): Dp = width * MAIN_ROWS / MAIN_COLUMNS

/** How tall the add-on hint is when drawn [width] wide, for an add-on of [addOnLength] digits. */
internal fun addOnHintHeight(
    width: Dp,
    addOnLength: Int = SUPPLEMENT_LENGTH,
): Dp = width * ADD_ON_ROWS / BarcodeHintArt.addOnBars(addOnLength).size

/**
 * Share of the scan window's width the add-on hint spans for [addOnLength] digits: an EAN-2 is drawn with the same
 * bar width as an EAN-5, so it's narrower (FIX-101).
 */
internal fun addOnHintShare(addOnLength: Int): Float = ADD_ON_HINT_SHARE * BarcodeHintArt.addOnBars(addOnLength).size / BarcodeHintArt.ADD_ON_MODULES

private const val SUPPLEMENT_LENGTH = 5

/**
 * The bottom of a comic's UPC-A, for under the scan window: bars cut off at the top, guards and the first and
 * last digits' bars running long into the digit line, digits printed as on the book: 7, 12345 67890, 4. Red
 * until the main code is confirmed, then green.
 */
@Composable
internal fun MainCodeHint(
    found: Boolean,
    width: Dp,
    modifier: Modifier = Modifier,
) {
    val color by animateColorAsState(if (found) HintFound else HintSeeking, label = "mainCodeHint")
    val measurer = rememberTextMeasurer()
    val digits = BarcodeHintArt.SAMPLE_UPC
    Canvas(
        modifier
            .semantics { contentDescription = if (found) "Barcode found" else "Looking for the barcode" }
            .size(width, mainCodeHintHeight(width)),
    ) {
        drawCard()
        val module = size.width / MAIN_COLUMNS
        val barsLeft = UPC_SIDE_MODULES * module
        BarcodeHintArt.upc.forEachIndexed { i, bar ->
            if (!bar) return@forEachIndexed
            val rows = BAR_ROWS + if (BarcodeHintArt.isLongUpcModule(i)) LONG_BAR_EXTRA_ROWS else 0
            drawRect(color, Offset(barsLeft + i * module, 0f), Size(module, rows * module))
        }
        // Placed by baseline, not by the text box's top, which carries the font's padding above the numerals
        // and pushed them down onto the bottom edge.
        val digitBaseline = (MAIN_ROWS - DIGIT_MARGIN_ROWS) * module
        val big = digitStyle(color, DIGIT_ROWS * module)
        // The middle ten, each under its own bars.
        for (i in 0 until 10) {
            val text = measurer.measure(digits[i + 1].toString(), big)
            val centre = barsLeft + (BarcodeHintArt.upcDigitStart(i) + 3.5f) * module
            drawText(text, topLeft = Offset(centre - text.size.width / 2f, digitBaseline - text.firstBaseline))
        }
        // Number system and check digit: smaller, outside the bars, on the same baseline as the others.
        val small = digitStyle(color, DIGIT_ROWS * module * 0.75f)
        val numberSystem = measurer.measure(digits.first().toString(), small)
        val check = measurer.measure(digits.last().toString(), small)
        val smallTop = digitBaseline - numberSystem.firstBaseline
        drawText(numberSystem, topLeft = Offset((barsLeft - numberSystem.size.width) / 2f, smallTop))
        val afterBars = barsLeft + BarcodeHintArt.UPC_MODULES * module
        drawText(check, topLeft = Offset(afterBars + (size.width - afterBars - check.size.width) / 2f, smallTop))
    }
}

/**
 * The top of a comic's add-on, for over the scan window: its five digits (or two, for [addOnLength] 2) with the bars
 * beneath, cut off at the bottom. Red until the add-on is confirmed, then green.
 */
@Composable
internal fun AddOnHint(
    found: Boolean,
    width: Dp,
    modifier: Modifier = Modifier,
    addOnLength: Int = SUPPLEMENT_LENGTH,
) {
    val color by animateColorAsState(if (found) HintFound else HintSeeking, label = "addOnHint")
    val measurer = rememberTextMeasurer()
    val digits = BarcodeHintArt.sampleAddOn(addOnLength)
    val bars = BarcodeHintArt.addOnBars(addOnLength)
    Canvas(
        modifier
            .semantics { contentDescription = if (found) "Add-on code found" else "Looking for the small add-on code" }
            .size(width, addOnHintHeight(width, addOnLength)),
    ) {
        drawCard()
        val module = size.width / bars.size
        val style = digitStyle(color, DIGIT_ROWS * module)
        // As printed on a comic: each digit over its own bars.
        digits.forEachIndexed { i, digit ->
            val text = measurer.measure(digit.toString(), style)
            val centre = (BarcodeHintArt.addOnDigitStart(i) + 3.5f) * module
            drawText(text, topLeft = Offset(centre - text.size.width / 2f, 0f))
        }
        val barsTop = (DIGIT_ROWS + DIGIT_GAP_ROWS) * module
        bars.forEachIndexed { i, bar ->
            if (bar) drawRect(color, Offset(i * module, barsTop), Size(module, BAR_ROWS * module))
        }
    }
}

/** A light backing, so the hint reads like the printed label it mimics over the dimmed camera view. */
private fun DrawScope.drawCard() = drawRoundRect(Color.White.copy(alpha = 0.9f), cornerRadius = CornerRadius(3.dp.toPx()))

/** Digits about [heightPx] tall: a font's line is a little taller than its numerals. */
private fun DrawScope.digitStyle(
    color: Color,
    heightPx: Float,
) = TextStyle(color = color, fontSize = (heightPx * 1.15f).toSp(), fontFamily = FontFamily.Monospace)
