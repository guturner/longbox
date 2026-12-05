package com.guturner.longbox.domain.scanning.repositories

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.common.Result

interface ComicBookBarcodeRepository {
    /** Exact match on the full code (UPC + 5-digit supplement), or null if unknown. */
    suspend fun findComicBookByBarcode(barcode: String): Result<ComicBook?>
}
