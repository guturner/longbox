package com.guturner.longbox.domain.collecting.entities

import com.guturner.longbox.domain.Fixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class ComicBookCollectionEntryTest {

    @Test
    fun testCatalogBarcodeIsTheCatalogsOwnWhenItDiffersFromTheScan() {
        // Given: linked by hand to an issue whose barcode Metron has wrong (FIX-93)
        val comic = Fixtures.comicBook(1, Fixtures.batmanComicBookSeries, "1").copy(upc = "76194134182900111")
        val entry = Fixtures.comicBookCollectionEntry(comic, addedAtMillis = 1L).copy(scannedBarcode = "76194134182900211")

        // When
        val catalogBarcode = entry.catalogBarcode

        // Then
        assertEquals("76194134182900111", catalogBarcode)
    }

    @Test
    fun testCatalogBarcodeIsNullWhenItMatchesTheScanOrIsUnknown() {
        // Given
        val comic = Fixtures.comicBook(1, Fixtures.batmanComicBookSeries, "1")
        val matching = Fixtures.comicBookCollectionEntry(comic.copy(upc = "000000000000"), addedAtMillis = 1L)
        val withoutUpc = Fixtures.comicBookCollectionEntry(comic, addedAtMillis = 2L)
        val unresolved = Fixtures.comicBookCollectionEntry(null, addedAtMillis = 3L)

        // When / Then
        assertNull(matching.catalogBarcode)
        assertNull(withoutUpc.catalogBarcode)
        assertNull(unresolved.catalogBarcode)
    }

    @Test
    fun testEntriesAreNotLinkedByHandByDefault() {
        // When
        val entry = Fixtures.comicBookCollectionEntry(null, addedAtMillis = 1L)

        // Then
        assertFalse(entry.isLinkedByHand)
    }

    @Test
    fun testCatalogBarcodeIsNullForACopyWithoutABarcode() {
        // Given: added by its title, though the catalog lists a barcode for the issue (FEAT-55)
        val comic = Fixtures.comicBook(1, Fixtures.batmanComicBookSeries, "1").copy(upc = "76194134182900111")

        // When
        val entry = Fixtures.comicBookCollectionEntry(comic, addedAtMillis = 1L).copy(scannedBarcode = null)

        // Then: there's no scan for it to differ from
        assertNull(entry.catalogBarcode)
    }
}
