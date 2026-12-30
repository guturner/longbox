package com.guturner.longbox.domain.marketplace.usecases

import com.guturner.longbox.domain.Fixtures
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.marketplace.entities.MarketplaceListings
import com.guturner.longbox.domain.marketplace.entities.PreferredListing
import com.guturner.longbox.domain.marketplace.entities.PriceCheck
import com.guturner.longbox.domain.marketplace.entities.SellerLookup
import com.guturner.longbox.domain.marketplace.repositories.ComicBookMarketplaceRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PriceCheckComicBookUseCaseTest {

    private val asked = mutableListOf<PriceCheck>()
    private val useCase = PriceCheckComicBookUseCase(
        object : ComicBookMarketplaceRepository {
            override suspend fun findListings(priceCheck: PriceCheck): Result<MarketplaceListings> {
                asked += priceCheck
                return Result.Success(MarketplaceListings(emptyList(), gradeMatched = false, fetchedAtEpochMillis = 0))
            }

            override suspend fun findPreferredListing(lookup: SellerLookup): Result<PreferredListing?> = Result.Success(null)
        },
    )

    private val batman2 = Fixtures.comicBook(1, Fixtures.batmanComicBookSeries, "2")

    @Test
    fun testPrintingComesFromTheScannedBarcode() {
        // Given: add-on 00212 is issue 2, Cover A, second printing
        val secondPrinting = Fixtures.comicBookCollectionEntry(batman2, addedAtMillis = 1).copy(scannedBarcode = "76194131581200212")

        // When
        val start = useCase.startingPoint(secondPrinting)

        // Then
        assertEquals(PriceCheck("Batman", "2", printing = 2), start)
    }

    @Test
    fun testCoverLetterComesFromTheScannedBarcode() {
        // Given: add-on 00221 is issue 2, Cover B, first printing
        val variant = Fixtures.comicBookCollectionEntry(batman2, addedAtMillis = 1).copy(scannedBarcode = "76194131581200221")

        // When / Then
        assertEquals(PriceCheck("Batman", "2", printing = 1, cover = "Cover B"), useCase.startingPoint(variant))
    }

    @Test
    fun testCoverAIsTheRegularCover() {
        // Given: add-on 00211 is Cover A
        val regular = Fixtures.comicBookCollectionEntry(batman2, addedAtMillis = 1).copy(scannedBarcode = "76194131581200211")

        // When / Then
        assertNull(useCase.startingPoint(regular)?.cover)
    }

    @Test
    fun testCoverPastHKeepsTheVariantsName() {
        // Given: add-on 00291 is cover 9, a ratio variant
        val ratio = Fixtures.comicBookCollectionEntry(batman2, addedAtMillis = 1)
            .copy(scannedBarcode = "76194131581200291", ownedCoverName = "1:25 Ratio")

        // When / Then
        assertEquals("1:25 Ratio", useCase.startingPoint(ratio)?.cover)
    }

    @Test
    fun testNoPrintingWhenTheBarcodeHasNoAddOn() {
        // Given: an older book with a bare UPC
        val bare = Fixtures.comicBookCollectionEntry(batman2, addedAtMillis = 1).copy(scannedBarcode = "761941315812")

        // When / Then
        assertNull(useCase.startingPoint(bare)?.printing)
    }

    @Test
    fun testUnresolvedCopiesCantBePriceChecked() {
        // Given
        val pending = Fixtures.comicBookCollectionEntry(comicBook = null, addedAtMillis = 1)

        // When / Then
        assertNull(useCase.startingPoint(pending))
    }

    @Test
    fun testACopyWhoseBarcodeCantBeReadStartsFromItsCoversName() {
        // Given
        val entry = ComicBookCollectionEntry(
            ComicBookCollectionEntryId("e"),
            "not a barcode",
            ComicBookCollectionEntryLifecycleState.IN_STACK,
            batman2,
            ownedCoverName = "1:25 Ratio",
            addedAtEpochMillis = 0,
        )

        // Then
        assertEquals(PriceCheck("Batman", "2", cover = "1:25 Ratio"), useCase.startingPoint(entry))
    }

    @Test
    fun testACopyWithoutABarcodeIsPricedAsItsComic() {
        // Given: added by title, so nothing says which printing it is (FEAT-55)
        val copy = Fixtures.comicBookCollectionEntry(batman2, addedAtMillis = 1).copy(scannedBarcode = null)

        // When / Then
        assertEquals(PriceCheck("Batman", "2"), useCase.startingPoint(copy))
    }
}
