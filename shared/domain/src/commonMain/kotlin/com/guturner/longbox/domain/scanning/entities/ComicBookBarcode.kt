package com.guturner.longbox.domain.scanning.entities

import com.guturner.longbox.domain.common.ComicBookBarcodeError
import com.guturner.longbox.domain.scanning.results.ComicBookBarcodeParseResult

/**
 * A direct-market comic barcode: a 12-digit UPC-A that identifies the *series*, plus a
 * 5-digit supplement (EAN-5 add-on) that identifies the *issue, cover variant and printing*.
 *
 * Supplement layout (Diamond Comic Distributors UPC guide; see docs/DATA-SOURCES.md):
 *   digits 1-3 = issue number, digit 4 = cover variant (1 = Cover A), digit 5 = printing.
 *
 * Older (pre-~1993) newsstand books, such as 1970s and 1980s Marvel, carry a 2-digit periodical add-on instead
 * (FIX-101): the issue within its year, which on a monthly is the cover month (Conan the Barbarian #131, Feb 1982:
 * 071486024989 02). It's kept as [periodicalCode], with [supplement] null. It restarts at 01 every year, so it tells
 * the issue apart only from the rest of that year's. Books with no add-on at all parse with both null.
 */
data class ComicBookBarcode(
    val upc: String,
    val supplement: String?,
    /** The 2-digit periodical add-on, or null. Never set alongside [supplement]. */
    val periodicalCode: String? = null,
) {

    /** The add-on as printed, of either length, or null. */
    val addOn: String? get() = supplement ?: periodicalCode

    /** The full code Metron stores in its `upc` field: 17 digits, 14 with a periodical add-on, or 12 with none. */
    val fullBarcode: String get() = upc + (addOn ?: "")

    /**
     * A periodical code as its cover prints it, which is how Metron stores the ones it has (FIX-101): these covers leave
     * the UPC's check digit off, so the 11 printed digits and the add-on make 13, Conan the Barbarian #101's
     * 0714860249808 for 071486024989 08. Null without a periodical code.
     */
    val printedPeriodicalBarcode: String? get() = periodicalCode?.let { upc.dropLast(1) + it }

    /**
     * True for a 1976-1993 newsstand code (FIX-101): its add-on names only a month, the same every year, so the code
     * doesn't tell one issue from the same month's in other years. Copies scanned with it are kept and linked one by one.
     */
    val isPeriodical: Boolean get() = periodicalCode != null

    /** Every form the catalog may hold this barcode in, as scanned first: for a periodical code, also as printed. */
    val catalogForms: List<String> get() = listOfNotNull(fullBarcode, printedPeriodicalBarcode)

    val issueNumberHint: Int? get() = supplement?.take(3)?.toIntOrNull()

    /** 1 = Cover A / regular edition, 2 = first variant, and so on. */
    val coverVariant: Int? get() = supplement?.get(3)?.digitToIntOrNull()

    val printing: Int? get() = supplement?.get(4)?.digitToIntOrNull()

    val isCoverA: Boolean get() = coverVariant == null || coverVariant == 1

    /** Same issue and printing, but Cover A. Used as a lookup fallback for variant covers. */
    fun asCoverA(): ComicBookBarcode = if (supplement == null || isCoverA) {
        this
    } else {
        copy(supplement = supplement.substring(0, 3) + "1" + supplement.substring(4))
    }

    /** A first printing, or a book that doesn't say (no add-on). */
    val isFirstPrinting: Boolean get() = printing == null || printing == 1

    /**
     * Same issue and cover, first printing. Metron usually lists only a first printing's UPC, so a later
     * printing (FIX-86: Batman/Superman #2, 00212) is looked up as the first.
     */
    fun asFirstPrinting(): ComicBookBarcode = if (supplement == null || isFirstPrinting) {
        this
    } else {
        copy(supplement = supplement.substring(0, 4) + "1")
    }

    override fun toString(): String = addOn?.let { "$upc $it" } ?: upc

    companion object {
        /**
         * Parses what a scanner returns. Accepts:
         *  - main symbol and add-on separately (ZXing reports the add-on as metadata),
         *  - a single 17-digit string (12 + 5) or 14-digit string (12 + 2), or
         *  - an EAN-13 with a leading 0, which is the same number as a UPC-A, or
         *  - the 11 digits a 1976-1986 newsstand cover prints, which leave off the UPC-A's check digit (FIX-101: Conan the
         *    Barbarian prints 0 71486 02498 for 071486024989), typed in by hand with the add-on given separately.
         */
        fun parse(
            main: String,
            addOn: String? = null,
        ): ComicBookBarcodeParseResult {
            val digits = main.filter { !it.isWhitespace() && it != '-' }
            val extra = addOn?.filter { !it.isWhitespace() }?.takeIf { it.isNotEmpty() }

            if (digits.any { !it.isDigit() } || extra?.any { !it.isDigit() } == true) {
                return ComicBookBarcodeParseResult.Invalid(ComicBookBarcodeError.NON_NUMERIC)
            }

            val (upc, supplement) = when {
                (digits.length == 17 || digits.length == 14) && extra == null -> digits.substring(0, 12) to digits.substring(12)
                digits.length == 13 && digits.startsWith('0') -> digits.substring(1) to extra
                digits.length == 12 -> digits to extra
                digits.length == 11 -> withCheckDigit(digits) to extra
                else -> return ComicBookBarcodeParseResult.Invalid(ComicBookBarcodeError.INVALID_LENGTH)
            }

            if (!hasValidCheckDigit(upc)) {
                return ComicBookBarcodeParseResult.Invalid(ComicBookBarcodeError.INVALID_CHECK_DIGIT)
            }

            return when (supplement?.length) {
                null -> ComicBookBarcodeParseResult.Valid(ComicBookBarcode(upc, null))

                5 -> ComicBookBarcodeParseResult.Valid(ComicBookBarcode(upc, supplement))

                // A 2-digit add-on is a periodical issue code, not a comic supplement (FIX-101).
                2 -> ComicBookBarcodeParseResult.Valid(ComicBookBarcode(upc, null, periodicalCode = supplement))

                else -> ComicBookBarcodeParseResult.Invalid(ComicBookBarcodeError.INVALID_SUPPLEMENT)
            }
        }

        /** A [code] kept with a copy as a barcode; null when it isn't one, or the copy has none (FEAT-55). */
        fun parseOrNull(code: String?): ComicBookBarcode? = code?.let { (parse(it) as? ComicBookBarcodeParseResult.Valid)?.barcode }

        /** GS1 mod-10 check digit for UPC-A: odd positions x3, even positions x1. */
        fun hasValidCheckDigit(upc: String): Boolean {
            if (upc.length != 12 || upc.any { !it.isDigit() }) return false
            return upc.last().digitToInt() == checkDigit(upc.take(11))
        }

        /** The UPC-A whose first 11 digits are [body]. */
        private fun withCheckDigit(body: String): String = body + checkDigit(body)

        private fun checkDigit(body: String): Int {
            val sum = body.map { it.digitToInt() }.withIndex().sumOf { (index, digit) -> if (index % 2 == 0) digit * 3 else digit }
            return (10 - sum % 10) % 10
        }
    }
}
