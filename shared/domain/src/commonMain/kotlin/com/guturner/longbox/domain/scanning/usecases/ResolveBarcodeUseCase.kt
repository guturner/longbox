package com.guturner.longbox.domain.scanning.usecases

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.scanning.entities.ResolvedBarcodeScan
import com.guturner.longbox.domain.scanning.repositories.ComicBookBarcodeRepository

/**
 * Server-side rule for turning a barcode into a catalog issue. Metron lists each issue's Cover A first printing
 * and, usually, its variant covers' first printings, so the code is tried, until one matches:
 *  1. exactly as scanned (Cover A, and variants the catalog lists),
 *  2. as the same cover's first printing (a later printing of a listed cover; FIX-86),
 *  3. as Cover A, same printing (variant digit -> 1),
 *  4. as Cover A, first printing,
 *  5. as Metron sometimes mistypes it (FIX-86): the main code's check digit entered twice, and the add-on cut to
 *     fit 17 digits, so Blue & Gold #2's 761941373065 00211 is stored as 76194137306550021. A match this way only
 *     counts if its issue number is the barcode's, since the mistyped form could be another issue's real code.
 *  6. for a 1970s-80s newsstand code, as its cover prints it (FIX-101): without the check digit, 13 digits, which is
 *     how Metron stores Conan the Barbarian #101's 071486024989 08, as 0714860249808.
 * The cover and printing actually owned are kept as [ResolvedBarcodeScan.ownedCoverName].
 */
class ResolveBarcodeUseCase(private val comicBookBarcodeRepository: ComicBookBarcodeRepository) {
    suspend operator fun invoke(barcode: ComicBookBarcode): Result<ResolvedBarcodeScan?> {
        val tries = listOf(barcode, barcode.asFirstPrinting(), barcode.asCoverA(), barcode.asCoverA().asFirstPrinting())
            .distinctBy { it.fullBarcode }
        for (attempt in tries) {
            when (val found = comicBookBarcodeRepository.findComicBookByBarcode(attempt.fullBarcode)) {
                is Result.Failure -> return found
                is Result.Success -> found.value?.let { return Result.Success(resolved(it, barcode)) }
            }
        }
        val mistyped = listOf(barcode, barcode.asCoverA().asFirstPrinting()).mapNotNull(::metronMistype).distinct()
        for (code in mistyped) {
            when (val found = comicBookBarcodeRepository.findComicBookByBarcode(code)) {
                is Result.Failure -> return found
                is Result.Success -> found.value?.takeIf { it.isIssue(barcode.issueNumberHint) }?.let { return Result.Success(resolved(it, barcode)) }
            }
        }
        barcode.printedPeriodicalBarcode?.let { printed ->
            when (val found = comicBookBarcodeRepository.findComicBookByBarcode(printed)) {
                is Result.Failure -> return found
                is Result.Success -> found.value?.let { return Result.Success(resolved(it, barcode)) }
            }
        }
        return Result.Success(null)
    }

    /** [barcode] as Metron's mistyped entries hold it, or null without an add-on to mistype. */
    private fun metronMistype(barcode: ComicBookBarcode): String? = barcode.supplement?.let { barcode.upc + barcode.upc.last() + it.dropLast(1) }

    private fun ComicBook.isIssue(number: Int?): Boolean = number != null && issueNumber.raw.trim().toIntOrNull() == number

    companion object {
        /**
         * [barcode] as a copy of [comicBook], naming the cover and printing it identifies. Public so a scan linked to its
         * comic by hand names its cover the same way (FIX-93).
         */
        fun resolved(
            comicBook: ComicBook,
            barcode: ComicBookBarcode,
        ): ResolvedBarcodeScan {
            val cover = if (barcode.isCoverA) {
                null
            } else {
                val listed = setOf(barcode.fullBarcode, barcode.asFirstPrinting().fullBarcode)
                val byUpc = comicBook.variantCovers.firstOrNull { it.upc in listed }
                // Fall back to catalog order: variant digit 2 is usually the first listed variant.
                val byPosition = barcode.coverVariant?.let { comicBook.variantCovers.getOrNull(it - 2) }
                (byUpc ?: byPosition)?.name ?: "Variant ${barcode.coverVariant}"
            }
            val printing = barcode.printing?.takeIf { !barcode.isFirstPrinting }?.let { "${ordinal(it)} Printing" }
            val owned = listOfNotNull(cover, printing).joinToString(", ").ifEmpty { null }
            return ResolvedBarcodeScan(comicBook, ownedCoverName = owned)
        }

        /** 2nd, 3rd, 4th…: printings stay in single digits, since the add-on has one digit for them. */
        private fun ordinal(n: Int): String = n.toString() + when (n) {
            1 -> "st"
            2 -> "nd"
            3 -> "rd"
            else -> "th"
        }
    }
}
