package com.guturner.longbox.testing

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.scanning.repositories.ComicBookScanRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * What a [ComicBookCollectionRepository], and the [ComicBookScanRepository] that adds to it, do, whether they're one of
 * the fakes the use case, view model and screen tests use or the real one against the real server
 * (`CollectionAgainstServerTest` in `:e2e`). What only the real one does, sending a queue of changes, is `RoamingTest`'s.
 */
abstract class ComicBookCollectionRepositoryContract {

    /** An account with no comics yet, seen from one of its devices. */
    interface Account {
        val collection: ComicBookCollectionRepository
        val scanner: ComicBookScanRepository

        /** Adds a comic with this [barcode] to the collection, already looked up. */
        suspend fun givenComic(barcode: ComicBookBarcode): ComicBookCollectionEntry

        suspend fun givenBox(): ContainerId

        /** The collection once this device's changes are with the server, as another of the account's devices finds it. */
        suspend fun settled(): List<ComicBookCollectionEntry>
    }

    /** Runs [test] on a fresh account. */
    protected abstract fun onAnAccount(test: suspend Account.() -> Unit): TestResult

    private suspend fun Account.shown(): List<ComicBookCollectionEntry> = collection.observeComicBookCollectionEntries().first()

    private fun Result<ComicBookCollectionEntry>.entry() = assertIs<Result.Success<ComicBookCollectionEntry>>(this).value

    @Test
    fun testAScanShowsAtOnceAndIsStillToBeLookedUp() = onAnAccount {
        // When
        val scanned = scanner.queueComicBookScan(BATMAN).entry()

        // Then
        assertEquals(BATMAN.fullBarcode, scanned.scannedBarcode)
        assertEquals(ComicBookCollectionEntryLifecycleState.PENDING, scanned.state)
        assertEquals(listOf(BATMAN.fullBarcode), shown().map { it.scannedBarcode })
        assertEquals(listOf(BATMAN.fullBarcode), settled().map { it.scannedBarcode })
    }

    @Test
    fun testAScanIntoABoxGoesInThatBox() = onAnAccount {
        // Given
        val box = givenBox()

        // When
        val scanned = scanner.queueComicBookScan(BATMAN, box).entry()

        // Then
        assertEquals(box, scanned.containerId)
        assertEquals(listOf<ContainerId?>(box), settled().map { it.containerId })
    }

    @Test
    fun testScanningAComicAlreadyThereIsAnotherCopyOfIt() = onAnAccount {
        // Given
        val owned = givenComic(BATMAN)

        // When
        scanner.queueComicBookScan(BATMAN).entry()

        // Then: one more copy, not one more entry
        assertEquals(listOf(owned.id to 2), shown().map { it.id to it.copyCount })
        assertEquals(listOf(owned.id to 2), settled().map { it.id to it.copyCount })
    }

    @Test
    fun testARemovedComicIsGoneAndTheOthersAreNot() = onAnAccount {
        // Given
        val removed = givenComic(BATMAN)
        val kept = givenComic(BATMAN_2)

        // When: removed, and removed again, as another device may have
        repeat(2) { assertIs<Result.Success<Unit>>(collection.removeComicBookCollectionEntry(removed.id)) }

        // Then
        assertEquals(listOf(kept.id), shown().map { it.id })
        assertEquals(listOf(kept.id), settled().map { it.id })
    }

    @Test
    fun testARefreshKeepsWhatsThere() = onAnAccount {
        // Given
        val comic = givenComic(BATMAN)

        // When
        assertIs<Result.Success<Unit>>(collection.refreshComicBookCollection())

        // Then
        assertEquals(listOf(comic.id), shown().map { it.id })
        assertTrue(shown().none { it.isQueuedOnDevice })
    }

    protected companion object {
        /** Absolute Batman #1 and #2, which `:e2e`'s stand-in for Metron knows. */
        val BATMAN = ComicBookBarcode("759606095582", "00111")
        val BATMAN_2 = ComicBookBarcode("759606095582", "00211")
    }
}
