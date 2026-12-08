package com.guturner.longbox.android

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.oned.UPCAWriter

/**
 * Bar patterns for the two scan-progress hints (#92): a cut-off corner of a real-looking comic barcode for
 * each half the scanner has to find. Built from a sample code with the real encodings, so the hints look like
 * the barcode the user is pointing at; tests decode them to prove it.
 */
internal object BarcodeHintArt {
    /** A made-up UPC-A in a comic's 7 number system, printed as 7 12345 67890 4 under the main hint. */
    const val SAMPLE_UPC = "712345678904"

    /** Issue 001, cover 1, printing 1. Its digits are drawn over the add-on hint. */
    const val SAMPLE_ADD_ON = "00111"

    private const val DIGIT_MODULES = 7

    /** UPC-A: 3-module guards at each end, 5 in the middle, and twelve 7-module digits. */
    const val UPC_MODULES = 95

    /** EAN-5: a 4-module start guard, five 7-module digits, and a 2-module separator between each. */
    const val ADD_ON_MODULES = 4 + 5 * DIGIT_MODULES + 4 * 2

    /**
     * Whether UPC-A module [index] belongs to a bar printed long, reaching down into the digit line: the three
     * guards, and the first and last digits (number system and check digit), which are printed outside the bars.
     */
    fun isLongUpcModule(index: Int): Boolean = index < 10 || index in 45..49 || index >= 85

    /** Where digit [index] of the UPC's middle ten starts, in modules: five each side of the middle guard. */
    fun upcDigitStart(index: Int): Int = if (index < 5) 10 + index * DIGIT_MODULES else 50 + (index - 5) * DIGIT_MODULES

    /** Where digit [index] of the add-on starts, in modules. */
    fun addOnDigitStart(index: Int): Int = 4 + index * (DIGIT_MODULES + 2)

    /** The whole UPC-A symbol, 95 modules, no quiet zones; true is a bar. */
    fun upcA(code: String): BooleanArray {
        val matrix = UPCAWriter().encode(code, BarcodeFormat.UPC_A, 0, 1, mapOf(EncodeHintType.MARGIN to 0))
        return BooleanArray(matrix.width) { x -> matrix.get(x, 0) }
    }

    /** EAN-5 add-on: start guard 1011, five digits in the L/G parity pattern its checksum picks, 01 between digits. */
    fun ean5(digits: String): BooleanArray {
        require(digits.length == 5 && digits.all(Char::isDigit)) { "An EAN-5 add-on is five digits" }
        val d = digits.map { it.digitToInt() }
        val checksum = (3 * (d[0] + d[2] + d[4]) + 9 * (d[1] + d[3])) % 10
        val bits = "1011" + d.zip(EAN5_PARITY[checksum].toList()) { digit, parity -> (if (parity == 'G') G_CODES else L_CODES)[digit] }.joinToString("01")
        return BooleanArray(bits.length) { bits[it] == '1' }
    }

    /** The main hint's bars. */
    val upc: BooleanArray by lazy { upcA(SAMPLE_UPC) }

    /** The add-on hint's bars. */
    val addOn: BooleanArray by lazy { ean5(SAMPLE_ADD_ON) }

    // From the GS1 add-on symbol spec (cross-checked against its 52495 worked example).
    private val L_CODES = listOf("0001101", "0011001", "0010011", "0111101", "0100011", "0110001", "0101111", "0111011", "0110111", "0001011")
    private val G_CODES = listOf("0100111", "0110011", "0011011", "0100001", "0011101", "0111001", "0000101", "0010001", "0001001", "0010111")
    private val EAN5_PARITY = listOf("GGLLL", "GLGLL", "GLLGL", "GLLLG", "LGGLL", "LLGGL", "LLLGG", "LGLGL", "LGLLG", "LLGLG")
}
