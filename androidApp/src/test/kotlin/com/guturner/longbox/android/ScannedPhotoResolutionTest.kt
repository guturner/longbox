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
 * Metron's catalog as it actually stands, typos included (looked up 2026-12-09).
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
    private val cityBoy3 = comic(
        72424,
        "City Boy",
        2023,
        "3",
        variants = listOf(
            ComicBookCover("Cover B Creees Lee Variant", null, "76194137799500321"),
            ComicBookCover("Cover C 1:25 Mike Choi Variant", null, "76194137799500331"),
        ),
    )

    /** Metron's `upc` filter as it answered for these books: only the first printing, and two Cover A typos. */
    private val metron = object : ComicBookBarcodeRepository {
        private val byUpc = mapOf(
            "76194131581200211" to batmanSuperman2,
            "76194137306550021" to blueAndGold2,
            "76194137799550031" to cityBoy3,
            "76194137799500321" to cityBoy3,
            "76194137799500331" to cityBoy3,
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
    fun testCoverAThatMetronMistypedResolvesBesideCorrectVariants() {
        // Metron has 76194137799550031 for 761941377995 00311; its variants are entered correctly
        assertEquals(ResolvedBarcodeScan(cityBoy3, ownedCoverName = null), scanAndResolve("761941377995_00311_city-boy-3.jpg"))
    }
}
