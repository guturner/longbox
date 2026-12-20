package com.guturner.longbox.domain.scanning.constants

/**
 * Which barcode the scanner waits for (FIX-101): the 12-digit UPC-A and an add-on of [addOnLength] digits. A book
 * printed without an add-on still scans in either format, once the scanner has looked for one long enough.
 */
enum class ComicBookBarcodeFormat(val addOnLength: Int) {
    /** Direct-market comics: the 5-digit issue, cover and printing supplement. The default. */
    UPC_WITH_5_DIGIT_ADD_ON(5),

    /** 1970s and 1980s newsstand comics, such as Marvel's: a 2-digit periodical code, the issue's month. */
    UPC_WITH_2_DIGIT_ADD_ON(2),
    ;

    companion object {
        val DEFAULT = UPC_WITH_5_DIGIT_ADD_ON
    }
}
