package com.guturner.longbox.domain.scanning.results

import com.guturner.longbox.domain.scanning.constants.ComicBookBarcodeError
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode

sealed interface ComicBookBarcodeParseResult {
    data class Valid(val barcode: ComicBookBarcode) : ComicBookBarcodeParseResult
    data class Invalid(val error: ComicBookBarcodeError) : ComicBookBarcodeParseResult
}
