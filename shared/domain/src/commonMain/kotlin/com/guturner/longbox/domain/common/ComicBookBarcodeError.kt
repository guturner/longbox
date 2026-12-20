package com.guturner.longbox.domain.common

enum class ComicBookBarcodeError(val message: String) {
    NON_NUMERIC("That barcode contains non-numeric characters."),
    INVALID_LENGTH("That doesn't look like a UPC. Comic barcodes have 12 digits (11 printed on 1976–1986 newsstand covers) plus a 5- or 2-digit add-on."),
    INVALID_CHECK_DIGIT("The barcode didn't read cleanly (check digit mismatch). Try again."),
    INVALID_SUPPLEMENT("The small add-on barcode should be 5 digits, or 2 on older newsstand books."),
}
