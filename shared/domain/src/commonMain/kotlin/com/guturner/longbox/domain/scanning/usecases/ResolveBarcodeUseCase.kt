package com.guturner.longbox.domain.scanning.usecases

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.scanning.entities.ResolvedBarcodeScan
import com.guturner.longbox.domain.scanning.repositories.ComicBookBarcodeRepository

/**
 * Server-side rule for turning a barcode into a catalog issue:
 *  1. exact match on UPC + supplement (works for Cover A and for variants the catalog lists),
 *  2. otherwise retry as Cover A (variant digit -> 1) and pick the matching variant cover.
 */
class ResolveBarcodeUseCase(private val comicBookBarcodeRepository: ComicBookBarcodeRepository) {
    suspend operator fun invoke(barcode: ComicBookBarcode): Result<ResolvedBarcodeScan?> {
        val exact = comicBookBarcodeRepository.findComicBookByBarcode(barcode.fullBarcode)
        if (exact is Result.Failure) return exact
        (exact as Result.Success).value?.let { return Result.Success(resolved(it, barcode)) }

        if (barcode.isCoverA) return Result.Success(null)

        return when (val fallback = comicBookBarcodeRepository.findComicBookByBarcode(barcode.asCoverA().fullBarcode)) {
            is Result.Failure -> fallback
            is Result.Success -> Result.Success(fallback.value?.let { resolved(it, barcode) })
        }
    }

    private fun resolved(
        comicBook: ComicBook,
        barcode: ComicBookBarcode,
    ): ResolvedBarcodeScan {
        if (barcode.isCoverA) return ResolvedBarcodeScan(comicBook, ownedCoverName = null)
        val byUpc = comicBook.variantCovers.firstOrNull { it.upc == barcode.fullBarcode }
        // Fall back to catalog order: variant digit 2 is usually the first listed variant.
        val byPosition = barcode.coverVariant?.let { comicBook.variantCovers.getOrNull(it - 2) }
        val name = (byUpc ?: byPosition)?.name ?: "Variant ${barcode.coverVariant}"
        return ResolvedBarcodeScan(comicBook, ownedCoverName = name)
    }
}
