package com.guturner.longbox.domain.scanning.usecases

import com.guturner.longbox.domain.Fixtures.absoluteBatmanComicBookSeries
import com.guturner.longbox.domain.Fixtures.comicBook
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.common.ComicBookBarcodeError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.scanning.results.ComicBookOwnership
import com.guturner.longbox.testing.FakeComicBookCollectionRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class CheckComicBookOwnershipUseCaseTest {

    private val upc = "759606095582"
    private val issue1 = comicBook(
        9,
        absoluteBatmanComicBookSeries,
        "1",
        variants = listOf(ComicBookCover("Cover B", null, "${upc}00121")),
    ).copy(
        coverA = ComicBookCover("Cover A", null, "${upc}00111"),
    )

    private fun owned(
        barcode: String?,
        comicBook: ComicBook?,
        cover: String? = null,
        state: ComicBookCollectionEntryLifecycleState = ComicBookCollectionEntryLifecycleState.IN_STACK,
    ) = ComicBookCollectionEntry(
        ComicBookCollectionEntryId(barcode ?: "no-barcode"),
        barcode,
        state,
        comicBook,
        cover,
        0,
    )

    @Test
    fun testExactCopyIsOwned() = runTest {
        // Given
        val ownedComic = owned("${upc}00111", issue1)

        val fakeComicBookCollectionRepository = FakeComicBookCollectionRepository(listOf(ownedComic))
        val checkComicBookOwnershipUseCase = CheckComicBookOwnershipUseCase(fakeComicBookCollectionRepository)

        // When
        val result = checkComicBookOwnershipUseCase(upc, "00111")

        // Then
        assertIs<ComicBookOwnership.Owned>(result)
    }

    @Test
    fun testPeriodicalCodeOwnedIsOnlyTheSameCodeNotTheSameIssue() = runTest {
        // Given: a February Conan the Barbarian, and a 12-digit-only scan of another (FIX-101)
        val conan = "071486024989"
        val ownedComics = listOf(owned("${conan}02", comicBook = null), owned(conan, comicBook = null))
        val check = CheckComicBookOwnershipUseCase(FakeComicBookCollectionRepository(ownedComics))

        // When
        val february = check(conan, "02")
        val august = check(conan, "08")

        // Then: February's code is in the collection, but it may be another year's February
        val same = assertIs<ComicBookOwnership.SamePeriodicalCode>(february)
        assertEquals(listOf(ownedComics.first()), same.copies)
        assertEquals("07148602498902", same.barcode.fullBarcode)
        assertIs<ComicBookOwnership.NotOwned>(august)
    }

    @Test
    fun testOtherCoverOfOwnedIssueIsFlagged() = runTest {
        // Given
        val ownedComic = owned("${upc}00111", issue1)

        val fakeComicBookCollectionRepository = FakeComicBookCollectionRepository(listOf(ownedComic))
        val checkComicBookOwnershipUseCase = CheckComicBookOwnershipUseCase(fakeComicBookCollectionRepository)

        // When
        val result = checkComicBookOwnershipUseCase(upc, "00121")

        // Then
        assertIs<ComicBookOwnership.OwnIssueDifferentCover>(result)
    }

    @Test
    fun testQueuedOfflineScanCountsAsOwned() = runTest {
        // Given

        // A comic bought while roaming is pending (no catalog data yet) but must still show as owned
        val pendingComicBook = owned(
            "${upc}00211",
            null,
            state = ComicBookCollectionEntryLifecycleState.PENDING,
        )

        val fakeComicBookCollectionRepository = FakeComicBookCollectionRepository(listOf(pendingComicBook))
        val checkComicBookOwnershipUseCase = CheckComicBookOwnershipUseCase(fakeComicBookCollectionRepository)

        // When
        val result00211 = checkComicBookOwnershipUseCase(upc, "00211")
        val result00311 = checkComicBookOwnershipUseCase(upc, "00311")

        // Then
        assertIs<ComicBookOwnership.Owned>(result00211)
        assertIs<ComicBookOwnership.NotOwned>(result00311)
    }

    @Test
    fun testInvalidBarcode() = runTest {
        // Given
        val ownedComic = owned("${upc}00111", issue1)

        val fakeComicBookCollectionRepository = FakeComicBookCollectionRepository(listOf(ownedComic))
        val checkComicBookOwnershipUseCase = CheckComicBookOwnershipUseCase(fakeComicBookCollectionRepository)

        // When
        val result = checkComicBookOwnershipUseCase("759606095583", "00111")

        // Then
        assertEquals(ComicBookBarcodeError.INVALID_CHECK_DIGIT, assertIs<ComicBookOwnership.Invalid>(result).error)
    }

    @Test
    fun testTheCatalogsCodeForTheCoverOwnedCountsToo() = runTest {
        // Given: Cover B, scanned with a sticker's code the catalog doesn't list
        val collection = FakeComicBookCollectionRepository(listOf(owned("761941385480", issue1, cover = "Cover B")))
        val check = CheckComicBookOwnershipUseCase(collection)

        // Then: that cover is owned, the regular one isn't, and a barcode with no add-on doesn't say which issue it is
        assertIs<ComicBookOwnership.Owned>(check(upc, "00121"))
        assertIs<ComicBookOwnership.OwnIssueDifferentCover>(check(upc, "00111"))
        assertIs<ComicBookOwnership.NotOwned>(check(upc, null))
        assertIs<ComicBookOwnership.NotOwned>(check(upc, "00211"))
    }

    @Test
    fun testACopyWithoutABarcodeIsFoundByTheCatalogsBarcode() = runTest {
        // Given: both added by title, one from before barcodes (FEAT-55)
        val beforeBarcodes = comicBook(10, absoluteBatmanComicBookSeries, "7")
        val check = CheckComicBookOwnershipUseCase(FakeComicBookCollectionRepository(listOf(owned(null, beforeBarcodes), owned(null, issue1))))

        // When / Then
        assertEquals(listOf(issue1), assertIs<ComicBookOwnership.Owned>(check(upc, "00111")).copies.map { it.comicBook })
        assertIs<ComicBookOwnership.OwnIssueDifferentCover>(check(upc, "00121"))
        assertIs<ComicBookOwnership.NotOwned>(check(upc, "00711"))
        assertIs<ComicBookOwnership.NotOwned>(check(upc, null))
    }
}
