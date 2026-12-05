package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.scanning.constants.ComicBookBarcodeError
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.scanning.results.ComicBookBarcodeParseResult
import kotlinx.coroutines.flow.first

/** Answer to "is the comic in my hand already in my longbox?" */
sealed interface ComicBookOwnership {
    /** Same issue, same cover, same printing. */
    data class Owned(val copies: List<ComicBookCollectionEntry>) : ComicBookOwnership

    /** Same series and issue number, but a different cover variant or printing. */
    data class OwnIssueDifferentCover(
        val copies: List<ComicBookCollectionEntry>,
        val barcode: ComicBookBarcode,
    ) : ComicBookOwnership

    data class NotOwned(val barcode: ComicBookBarcode) : ComicBookOwnership

    data class Invalid(val error: ComicBookBarcodeError) : ComicBookOwnership
}

/**
 * Works entirely against the locally cached collection (plus queued offline scans), so it runs
 * in a shop with no signal. The barcode alone is enough: UPC = series, supplement = issue/cover/printing.
 */
class CheckComicBookOwnershipUseCase(private val comicBookCollectionRepository: ComicBookCollectionRepository) {
    suspend operator fun invoke(
        mainCode: String,
        addOn: String?,
    ): ComicBookOwnership {
        val barcode = when (val parsed = ComicBookBarcode.parse(mainCode, addOn)) {
            is ComicBookBarcodeParseResult.Invalid -> return ComicBookOwnership.Invalid(parsed.error)
            is ComicBookBarcodeParseResult.Valid -> parsed.barcode
        }
        return check(barcode, comicBookCollectionRepository.observeComicBookCollectionEntries().first())
    }

    fun check(
        barcode: ComicBookBarcode,
        entries: List<ComicBookCollectionEntry>,
    ): ComicBookOwnership {
        val exact = entries.filter { entry -> barcode.fullBarcode in entry.knownCodes() }
        if (exact.isNotEmpty()) return ComicBookOwnership.Owned(exact)

        val issue = barcode.issueNumberHint
        val sameIssue = if (barcode.supplement == null || issue == null) {
            emptyList()
        } else {
            entries.filter { entry ->
                entry.knownCodes().any { code -> code.length == 17 && code.startsWith(barcode.upc) && code.substring(12, 15).toInt() == issue }
            }
        }
        return if (sameIssue.isNotEmpty()) ComicBookOwnership.OwnIssueDifferentCover(sameIssue, barcode) else ComicBookOwnership.NotOwned(barcode)
    }

    /** The code that was scanned for this copy, plus the catalog's codes for the cover it is. */
    private fun ComicBookCollectionEntry.knownCodes(): Set<String> = buildSet {
        add(scannedBarcode)
        val comicBook = comicBook ?: return@buildSet
        if (ownedCoverName == null) {
            comicBook.coverA.upc?.let(::add)
        } else {
            comicBook.variantCovers.filter { it.name == ownedCoverName }.mapNotNullTo(this) { it.upc }
        }
    }
}
