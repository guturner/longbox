package com.guturner.longbox.android

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.collecting.entities.ComicBookIssueNumber
import com.guturner.longbox.domain.collecting.entities.ComicBookSeries
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.scanning.entities.ResolvedBarcodeScan
import com.guturner.longbox.domain.scanning.repositories.ComicBookBarcodeRepository
import com.guturner.longbox.domain.scanning.results.ComicBookBarcodeParseResult
import com.guturner.longbox.domain.scanning.usecases.ResolveBarcodeUseCase
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/**
 * FIX-86 (#151), end to end: the photo from the issue, read by the camera's decoder, then resolved against
 * Metron's catalog as it actually stands, typos included (looked up 2026-12-09). City Boy #3's photo isn't here:
 * its add-on is too blurred to read in one frame (the live scanner read it), and its Metron typo is covered by
 * ResolveBarcodeUseCaseTest.
 */
class ScannedPhotoResolutionTest {

    private val dc = ComicBookPublisher(PublisherId(1), "DC Comics")

    private fun comic(
        id: Long,
        series: String,
        year: Int,
        number: String,
        variants: List<ComicBookCover> = emptyList(),
    ) = ComicBook(
        id = ComicBookId(id),
        publisher = dc,
        series = ComicBookSeries(ComicBookSeriesId(id), series, series, 1, year),
        issueNumber = ComicBookIssueNumber(number),
        title = null,
        coverDate = null,
        storeDate = null,
        summary = null,
        coverA = ComicBookCover("Cover A", null, null),
        variantCovers = variants,
        credits = emptyList(),
        storyArcs = emptyList(),
        upc = null,
    )

    private val batmanSuperman2 = comic(49716, "Batman / Superman", 2013, "2")
    private val blueAndGold2 = comic(36486, "Blue & Gold", 2021, "2")
    private val conan101 = comic(101, "Conan the Barbarian", 1970, "101")

    /** Metron's `upc` filter as it answered for these books: only the first printing, and two Cover A typos. */
    private val metron = object : ComicBookBarcodeRepository {
        private val byUpc = mapOf(
            "76194131581200211" to batmanSuperman2,
            "76194137306550021" to blueAndGold2,
            // FIX-101: #101 (Aug 1979) as Metron has it, 2026-12-20: the printed digits, no check digit
            "0714860249808" to conan101,
        )

        override suspend fun findComicBookByBarcode(barcode: String): Result<ComicBook?> = Result.Success(byUpc[barcode])
    }

    private val decoder = ComicBarcodeDecoder()

    /** Reads [photo] as the camera would, then resolves it the way the server does. */
    private fun scanAndResolve(photo: String): ResolvedBarcodeScan {
        val frame = assertNotNull(BarcodePhotos.readLuma(BarcodePhotos.file(photo)), "$photo isn't a readable JPG")
        val read = assertNotNull(BarcodePhotos.decode(decoder, frame), "No barcode found in $photo")
        val barcode = assertIs<ComicBookBarcodeParseResult.Valid>(ComicBookBarcode.parse(read.mainCode, read.addOn)).barcode
        val resolved = runBlocking { ResolveBarcodeUseCase(metron)(barcode) }
        return assertNotNull(assertIs<Result.Success<ResolvedBarcodeScan?>>(resolved).value, "$photo (${barcode.fullBarcode}) wasn't found")
    }

    @Test
    fun testSecondPrintingResolvesToItsIssue() {
        // Metron lists only the first printing's UPC, 76194131581200211
        assertEquals(
            ResolvedBarcodeScan(batmanSuperman2, ownedCoverName = "2nd Printing"),
            scanAndResolve("761941315812_00212_batman-superman-2-second-printing.jpg"),
        )
    }

    @Test
    fun testCoverAThatMetronMistypedResolves() {
        // Metron has 76194137306550021 for 761941373065 00211
        assertEquals(ResolvedBarcodeScan(blueAndGold2, ownedCoverName = null), scanAndResolve("761941373065_00211_blue-and-gold-2.jpg"))
    }

    @Test
    fun testNewsstandTwoDigitAddOnIsLookedUpWithItsMonth() {
        // FIX-101 (#212): Conan the Barbarian #131, Feb 1982, is read with its month rather than as 12 digits alone…
        val frame = assertNotNull(BarcodePhotos.readLuma(BarcodePhotos.file("071486024989_02_conan-the-barbarian-131-newsstand.jpg")))
        val read = assertNotNull(BarcodePhotos.decode(decoder, frame))
        val barcode = assertIs<ComicBookBarcodeParseResult.Valid>(ComicBookBarcode.parse(read.mainCode, read.addOn)).barcode
        assertEquals("07148602498902", barcode.fullBarcode)

        // …but Metron has no UPC on any Conan the Barbarian (1970) issue (scripts/metron-upc-probe.py, 2026-12-20), so
        // it's left unmatched, for linking by hand
        assertEquals(Result.Success(null), runBlocking { ResolveBarcodeUseCase(metron)(barcode) })
    }

    @Test
    fun testNewsstandAugustResolvesThroughItsPrintedDigits() {
        // FIX-101 (#212): the August photo, 071486024989 08, is #101 as Metron stores it, 0714860249808
        assertEquals(ResolvedBarcodeScan(conan101, ownedCoverName = null), scanAndResolve("071486024989_08_conan-the-barbarian-newsstand-august.jpg"))
    }
}
