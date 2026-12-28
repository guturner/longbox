package com.guturner.longbox.domain.scanning.usecases

import com.guturner.longbox.domain.FakeComicBookBarcodeRepository
import com.guturner.longbox.domain.Fixtures.absoluteBatmanComicBookSeries
import com.guturner.longbox.domain.Fixtures.comicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookBarcodeError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.scanning.entities.ResolvedBarcodeScan
import com.guturner.longbox.domain.scanning.results.ComicBookBarcodeParseResult
import com.guturner.longbox.testing.FakeComicBookCollectionRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QueueComicBookScanUseCaseTest {

    private val upc = "759606095582"
    private val coverA = "${upc}00111"
    private val coverB = "${upc}00121"

    private val issue = comicBook(
        id = 9,
        series = absoluteBatmanComicBookSeries,
        number = "1",
        variants = listOf(ComicBookCover("Cover B Jim Lee", null, coverB), ComicBookCover("Cover C", null, "${upc}00131")),
    )

    private fun barcode(code: String) = (ComicBookBarcode.parse(code) as ComicBookBarcodeParseResult.Valid).barcode

    @Test
    fun testInvalidScanNeverReachesRepository() = runTest {
        // Given
        val fakeComicBookCollectionRepository = FakeComicBookCollectionRepository()

        // When
        val result = QueueComicBookScanUseCase(fakeComicBookCollectionRepository)("759606095583", "00111")

        // Then
        val error = assertIs<Result.Failure>(result).error
        assertEquals(ApplicationError.InvalidBarcode(ComicBookBarcodeError.INVALID_CHECK_DIGIT), error)
        assertTrue(fakeComicBookCollectionRepository.entries.value.isEmpty())
    }

    @Test
    fun testValidScanIsQueued() = runTest {
        // Given
        val fakeComicBookCollectionRepository = FakeComicBookCollectionRepository()

        // When
        QueueComicBookScanUseCase(fakeComicBookCollectionRepository)(upc, "00111")

        // Then
        assertEquals(listOf(coverA), fakeComicBookCollectionRepository.entries.value.map { it.scannedBarcode })
    }

    @Test
    fun testCoverAResolvesWithoutVariantName() = runTest {
        val resolved = ResolveBarcodeUseCase(FakeComicBookBarcodeRepository(mapOf(coverA to issue)))(barcode(coverA))

        val scan = assertIs<Result.Success<*>>(resolved).value
        assertEquals(issue, (scan as ResolvedBarcodeScan).comicBook)
        assertNull(scan.ownedCoverName)
    }

    @Test
    fun testUnlistedVariantFallsBackToCoverAAndNamesTheVariant() = runTest {
        // Given: the catalog only indexes the Cover A code
        val lookup = FakeComicBookBarcodeRepository(mapOf(coverA to issue))

        // When
        val result = ResolveBarcodeUseCase(lookup)(barcode(coverB))

        // Then
        val scan = assertIs<Result.Success<ResolvedBarcodeScan?>>(result).value!!
        assertEquals(listOf(coverB, coverA), lookup.queried)
        assertEquals("Cover B Jim Lee", scan.ownedCoverName)
    }

    @Test
    fun testUnknownCoverAOnlyAlsoTriesMetronsMistypedForm() = runTest {
        // Given
        val lookup = FakeComicBookBarcodeRepository(emptyMap())

        // When
        val result = ResolveBarcodeUseCase(lookup)(barcode(coverA))

        // Then: no printing or cover fallbacks for a Cover A first printing, just the mistyped form (FIX-86)
        assertNull(assertIs<Result.Success<*>>(result).value)
        assertEquals(listOf(coverA, "${upc}20011"), lookup.queried)
    }
}
