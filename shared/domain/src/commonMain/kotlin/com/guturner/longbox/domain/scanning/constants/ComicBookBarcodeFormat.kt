package com.guturner.longbox.domain.scanning.constants

/**
 * Which barcode the scanner waits for (FIX-101): the 12-digit UPC-A and an add-on of [addOnLength] digits. A book
 * printed without an add-on still scans in either format, once the scanner has looked for one long enough.
 */
enum class ComicBookBarcodeFormat(val addOnLength: Int) {
    /** 1993 to now, direct market and newsstand: the 5-digit issue, cover and printing supplement. The default. */
    UPC_WITH_5_DIGIT_ADD_ON(5),

    /**
     * 1976-1993 newsstand: a 2-digit periodical code, the cover month, recycled every year. Until 1986 the cover
     * prints the UPC as 11 digits, without its check digit, but the bars still encode all 12, so it scans the same.
     */
    UPC_WITH_2_DIGIT_ADD_ON(2),
    ;

    companion object {
        val DEFAULT = UPC_WITH_5_DIGIT_ADD_ON
    }
}
