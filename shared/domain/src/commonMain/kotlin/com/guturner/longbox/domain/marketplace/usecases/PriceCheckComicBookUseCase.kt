package com.guturner.longbox.domain.marketplace.usecases

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.marketplace.entities.MarketplaceListings
import com.guturner.longbox.domain.marketplace.entities.PriceCheck
import com.guturner.longbox.domain.marketplace.repositories.ComicBookMarketplaceRepository
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.scanning.results.ComicBookBarcodeParseResult

/** Price Check on a copy in the collection (FEAT-42): live marketplace listings for the details asked about. */
class PriceCheckComicBookUseCase(private val comicBookMarketplaceRepository: ComicBookMarketplaceRepository) {

    suspend operator fun invoke(priceCheck: PriceCheck): Result<MarketplaceListings> = comicBookMarketplaceRepository.findListings(priceCheck)

    /**
     * Where a price check starts for [entry]: its comic, and the printing and cover its scanned barcode names (the
     * add-on's last two digits: cover 1 is A, 2 is B, up to 8 for H). A cover numbered past H keeps the variant's
     * own name. Null for a copy the catalog hasn't identified yet.
     */
    fun startingPoint(entry: ComicBookCollectionEntry): PriceCheck? {
        val comicBook = entry.comicBook ?: return null
        val barcode = (ComicBookBarcode.parse(entry.scannedBarcode) as? ComicBookBarcodeParseResult.Valid)?.barcode
        val cover = when (val digit = barcode?.coverVariant) {
            null -> entry.ownedCoverName
            in 1..PriceCheck.COVER_LETTERS.size -> PriceCheck.letteredCover(PriceCheck.COVER_LETTERS[digit - 1])
            else -> entry.ownedCoverName
        }
        return PriceCheck.forComicBook(comicBook, printing = barcode?.printing, cover = cover)
    }
}
