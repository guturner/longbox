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

    data class NotOwned(val barcode: ComicBookBarcode) : ComicBookOwnership

    data class Invalid(val error: ComicBookBarcodeError) : ComicBookOwnership
}
