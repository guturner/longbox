package com.guturner.longbox.domain.scanning.results

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookBarcodeError
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode

/** Answer to "is the comic in my hand already in my longbox?" */
sealed interface ComicBookOwnership {
    /** Same issue, same cover, same printing. */
    data class Owned(val copies: List<ComicBookCollectionEntry>) : ComicBookOwnership

    /** Same series and issue number, but a different cover variant or printing. */
    data class OwnIssueDifferentCover(
        val copies: List<ComicBookCollectionEntry>,
        val barcode: ComicBookBarcode,
    ) : ComicBookOwnership

    /**
     * A 1976-1993 newsstand code the collection already has (FIX-101). The code names only a month, so these copies
     * may be another year's issue: whether this is a copy of one of them can't be told from the barcode.
     */
    data class SamePeriodicalCode(
        val copies: List<ComicBookCollectionEntry>,
        val barcode: ComicBookBarcode,
    ) : ComicBookOwnership

    data class NotOwned(val barcode: ComicBookBarcode) : ComicBookOwnership

    data class Invalid(val error: ComicBookBarcodeError) : ComicBookOwnership
}
