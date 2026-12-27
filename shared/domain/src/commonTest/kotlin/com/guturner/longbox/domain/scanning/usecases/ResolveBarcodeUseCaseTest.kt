package com.guturner.longbox.domain.scanning.usecases

import com.guturner.longbox.domain.FakeComicBookBarcodeRepository
import com.guturner.longbox.domain.Fixtures
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.scanning.entities.ResolvedBarcodeScan
import com.guturner.longbox.domain.scanning.repositories.ComicBookBarcodeRepository
import com.guturner.longbox.domain.scanning.results.ComicBookBarcodeParseResult
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Turning a scanned barcode into a catalog issue, including printings Metron doesn't list (FIX-86). */
class ResolveBarcodeUseCaseTest {

    /** Batman/Superman (2013) #2 as Metron lists it: Cover A's first printing, and a Cover B. */
    private val batmanSuperman2: ComicBook = Fixtures.comicBook(
        id = 2,
        series = Fixtures.batmanComicBookSeries,
        number = "2",
        variants = listOf(ComicBookCover("Cover B Jim Lee Variant", null, "76194131581200221")),
    )

    private val catalog = FakeComicBookBarcodeRepository(mapOf("76194131581200211" to batmanSuperman2, "76194131581200221" to batmanSuperman2))
    private val resolve = ResolveBarcodeUseCase(catalog)

    private fun barcode(addOn: String) = assertIs<ComicBookBarcodeParseResult.Valid>(ComicBookBarcode.parse("761941315812", addOn)).barcode

    private suspend fun ownedCoverOf(addOn: String): String? =
        assertIs<Result.Success<ResolvedBarcodeScan?>>(resolve(barcode(addOn))).value?.also { assertEquals(batmanSuperman2, it.comicBook) }?.ownedCoverName

    @Test
    fun testCoverAFirstPrintingMatchesExactly() = runTest {
        assertEquals(null, ownedCoverOf("00211"))
        assertEquals(listOf("76194131581200211"), catalog.queried)
    }

    @Test
    fun testSecondPrintingResolvesThroughTheFirst() = runTest {
        // FIX-86: the issue's photo, a Cover A second printing; Metron only lists the first printing's UPC
        assertEquals("2nd Printing", ownedCoverOf("00212"))
        assertEquals(listOf("76194131581200212", "76194131581200211"), catalog.queried)
    }

    @Test
    fun testListedVariantMatchesExactlyAndKeepsItsName() = runTest {
        assertEquals("Cover B Jim Lee Variant", ownedCoverOf("00221"))
        assertEquals(listOf("76194131581200221"), catalog.queried)
    }

    @Test
    fun testLaterPrintingOfAListedVariant() = runTest {
        // Cover B, 3rd printing: found as Cover B's first printing, named for both
        assertEquals("Cover B Jim Lee Variant, 3rd Printing", ownedCoverOf("00223"))
        assertEquals(listOf("76194131581200223", "76194131581200221"), catalog.queried)
    }

    @Test
    fun testUnlistedVariantFallsBackToCoverA() = runTest {
        // Cover C isn't listed: Cover A's first printing finds the issue; the name comes from its position
        assertEquals("Variant 3", ownedCoverOf("00231"))
        assertEquals(listOf("76194131581200231", "76194131581200211"), catalog.queried)
    }

    @Test
    fun testUnlistedVariantLaterPrintingTriesEveryForm() = runTest {
        // Cover C, 4th printing: as scanned, Cover C 1st, Cover A 4th, then Cover A 1st
        assertEquals("Variant 3, 4th Printing", ownedCoverOf("00234"))
        assertEquals(listOf("76194131581200234", "76194131581200231", "76194131581200214", "76194131581200211"), catalog.queried)
    }

    @Test
    fun testNothingMatchesIsNotFound() = runTest {
        // Given
        val empty = FakeComicBookBarcodeRepository(emptyMap())

        // When
        val result = ResolveBarcodeUseCase(empty)(barcode("00212"))

        // Then: tried as scanned, as the first printing, and as Metron mistypes it, then gave up
        assertEquals(Result.Success(null), result)
        assertEquals(listOf("76194131581200212", "76194131581200211", "76194131581220021"), empty.queried)
    }

    @Test
    fun testNoAddOnIsTriedOnce() = runTest {
        // Given: Batman: Earth One Special Preview Edition prints no add-on (FIX-86)
        val earthOne = assertIs<ComicBookBarcodeParseResult.Valid>(ComicBookBarcode.parse("761941312392", null)).barcode
        val empty = FakeComicBookBarcodeRepository(emptyMap())

        // When
        ResolveBarcodeUseCase(empty)(earthOne)

        // Then
        assertEquals(listOf("761941312392"), empty.queried)
    }

    @Test
    fun testPeriodicalAddOnIsLookedUpWithItsTwoDigits() = runTest {
        // Given: Conan the Barbarian #131, a February 1982 Marvel newsstand book (FIX-101)
        val conan131 = Fixtures.comicBook(id = 131, series = Fixtures.batmanComicBookSeries, number = "131")
        val metron = FakeComicBookBarcodeRepository(mapOf("07148602498902" to conan131))
        val scanned = assertIs<ComicBookBarcodeParseResult.Valid>(ComicBookBarcode.parse("071486024989", "02")).barcode

        // When
        val result = ResolveBarcodeUseCase(metron)(scanned)

        // Then: found by all 14 digits, once, with no cover or printing to name
        assertEquals(Result.Success(ResolvedBarcodeScan(conan131, ownedCoverName = null)), result)
        assertEquals(listOf("07148602498902"), metron.queried)
    }

    @Test
    fun testPeriodicalAddOnIsLookedUpAsItsCoverPrintsIt() = runTest {
        // Given: Metron stores Conan the Barbarian #101 (Aug 1979) without the check digit the cover leaves off (FIX-101)
        val conan101 = Fixtures.comicBook(id = 101, series = Fixtures.batmanComicBookSeries, number = "101")
        val metron = FakeComicBookBarcodeRepository(mapOf("0714860249808" to conan101))
        val scanned = assertIs<ComicBookBarcodeParseResult.Valid>(ComicBookBarcode.parse("071486024989", "08")).barcode

        // When
        val result = ResolveBarcodeUseCase(metron)(scanned)

        // Then: tried as scanned, then as printed
        assertEquals(Result.Success(ResolvedBarcodeScan(conan101, ownedCoverName = null)), result)
        assertEquals(listOf("07148602498908", "0714860249808"), metron.queried)
    }

    @Test
    fun testCatalogFailureDuringThePrintedLookupIsReported() = runTest {
        // Given
        val down = object : ComicBookBarcodeRepository {
            override suspend fun findComicBookByBarcode(barcode: String): Result<ComicBook?> =
                if (barcode.length == 13) Result.Failure(ApplicationError.Offline) else Result.Success(null)
        }
        val scanned = assertIs<ComicBookBarcodeParseResult.Valid>(ComicBookBarcode.parse("071486024989", "08")).barcode

        // When / Then
        assertEquals(Result.Failure(ApplicationError.Offline), ResolveBarcodeUseCase(down)(scanned))
    }

    @Test
    fun testCatalogFailureStopsTheFallbacks() = runTest {
        // Given: Metron is unreachable
        val down = object : ComicBookBarcodeRepository {
            val queried = mutableListOf<String>()

            override suspend fun findComicBookByBarcode(barcode: String): Result<ComicBook?> {
                queried += barcode
                return Result.Failure(ApplicationError.Offline)
            }
        }

        // When
        val result = ResolveBarcodeUseCase(down)(barcode("00212"))

        // Then: the error, not a "not found", so the scan is retried later
        assertEquals(Result.Failure(ApplicationError.Offline), result)
        assertEquals(listOf("76194131581200212"), down.queried)
    }

    @Test
    fun testMetronsMistypedCoverAIsFound() = runTest {
        // Given: Blue & Gold (2021) #2 as Metron has it (FIX-86): 761941373065 00211 stored as 76194137306550021
        val blueAndGold2 = Fixtures.comicBook(id = 36486, series = Fixtures.batmanComicBookSeries, number = "2")
        val metron = FakeComicBookBarcodeRepository(mapOf("76194137306550021" to blueAndGold2))
        val scanned = assertIs<ComicBookBarcodeParseResult.Valid>(ComicBookBarcode.parse("761941373065", "00211")).barcode

        // When
        val result = ResolveBarcodeUseCase(metron)(scanned)

        // Then: found as Cover A, after the real code came up empty
        assertEquals(Result.Success(ResolvedBarcodeScan(blueAndGold2, ownedCoverName = null)), result)
        assertEquals(listOf("76194137306500211", "76194137306550021"), metron.queried)
    }

    @Test
    fun testVariantOfAnIssueWhoseCoverAIsMistyped() = runTest {
        // Given: City Boy (2023) #3 as Metron has it: Cover A mistyped, its variants entered correctly
        val cityBoy3 = Fixtures.comicBook(
            id = 72424,
            series = Fixtures.batmanComicBookSeries,
            number = "3",
            variants = listOf(
                ComicBookCover("Cover B Creees Lee Variant", null, "76194137799500321"),
                ComicBookCover("Cover C 1:25 Mike Choi Variant", null, "76194137799500331"),
            ),
        )
        val metron = FakeComicBookBarcodeRepository(
            mapOf("76194137799550031" to cityBoy3, "76194137799500321" to cityBoy3, "76194137799500331" to cityBoy3),
        )
        fun scanned(addOn: String) = assertIs<ComicBookBarcodeParseResult.Valid>(ComicBookBarcode.parse("761941377995", addOn)).barcode

        // When: the issue's photo, Cover A, and a 2nd printing of Cover A
        val coverA = ResolveBarcodeUseCase(metron)(scanned("00311"))
        val coverASecondPrinting = ResolveBarcodeUseCase(metron)(scanned("00312"))
        val coverB = ResolveBarcodeUseCase(metron)(scanned("00321"))

        // Then
        assertEquals(Result.Success(ResolvedBarcodeScan(cityBoy3, ownedCoverName = null)), coverA)
        assertEquals(Result.Success(ResolvedBarcodeScan(cityBoy3, ownedCoverName = "2nd Printing")), coverASecondPrinting)
        assertEquals(Result.Success(ResolvedBarcodeScan(cityBoy3, ownedCoverName = "Cover B Creees Lee Variant")), coverB)
    }

    @Test
    fun testMistypedMatchOfAnotherIssueIsIgnored() = runTest {
        // Given: the mistyped form of #2 happens to be issue #500's real code in the same series
        val issue500 = Fixtures.comicBook(id = 500, series = Fixtures.batmanComicBookSeries, number = "500")
        val metron = FakeComicBookBarcodeRepository(mapOf("76194137306550021" to issue500))
        val scanned = assertIs<ComicBookBarcodeParseResult.Valid>(ComicBookBarcode.parse("761941373065", "00211")).barcode

        // When / Then: not #2, so not a match
        assertEquals(Result.Success(null), ResolveBarcodeUseCase(metron)(scanned))
    }

    @Test
    fun testCatalogFailureDuringTheMistypedLookupIsReported() = runTest {
        // Given: Metron answers "no match" for the real code, then becomes unreachable
        val flaky = object : ComicBookBarcodeRepository {
            override suspend fun findComicBookByBarcode(barcode: String): Result<ComicBook?> =
                if (barcode == "76194137306500211") Result.Success(null) else Result.Failure(ApplicationError.RateLimited(60))
        }
        val scanned = assertIs<ComicBookBarcodeParseResult.Valid>(ComicBookBarcode.parse("761941373065", "00211")).barcode

        // When / Then: retried later rather than given up on
        assertEquals(Result.Failure(ApplicationError.RateLimited(60)), ResolveBarcodeUseCase(flaky)(scanned))
    }

    @Test
    fun testAVariantTheCatalogDoesntNameIsCalledByItsNumberAndPrinting() = runTest {
        // Then: past the listed covers, and in the printings after the first
        assertEquals("Variant 5", ownedCoverOf("00251"))
        assertEquals("Variant 5, 3rd Printing", ownedCoverOf("00253"))
        assertEquals("4th Printing", ownedCoverOf("00214"))
    }
}
