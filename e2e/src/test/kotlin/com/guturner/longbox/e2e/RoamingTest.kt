package com.guturner.longbox.e2e

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.e2e.Longbox.Companion.ABSOLUTE_BATMAN_ADD_ON
import com.guturner.longbox.e2e.Longbox.Companion.ABSOLUTE_BATMAN_ID
import com.guturner.longbox.e2e.Longbox.Companion.ABSOLUTE_BATMAN_UPC
import com.guturner.longbox.e2e.Longbox.Companion.OWNER
import com.guturner.longbox.server.FakeMetron
import kotlinx.coroutines.flow.first
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Away from home, where the NAS doesn't route: changes wait in the device's outbox and are replayed, once and in
 * order, when it's back (docs/ARCHITECTURE.md, "Offline-first"). Here the server is real and the outbox is the
 * app's; only the network comes and goes.
 */
class RoamingTest {
    private suspend fun AppClient.entries(): List<ComicBookCollectionEntry> = collectionRepository.observeComicBookCollectionEntries().first()

    private suspend fun AppClient.scanAbsoluteBatman(targetBox: Container? = null) =
        assertIs<Result.Success<ComicBookCollectionEntry>>(queueComicBookScan(ABSOLUTE_BATMAN_UPC, ABSOLUTE_BATMAN_ADD_ON, targetBox?.id)).value

    /** Home again: the outbox drains, and the device's library is the server's. */
    private suspend fun AppClient.syncedLibrary(): List<ComicBookCollectionEntry> = eventually {
        syncRepository.syncNow()
        collectionRepository.refreshComicBookCollection()
        entries().takeIf { entries -> entries.none { it.isQueuedOnDevice || it.state == ComicBookCollectionEntryLifecycleState.PENDING } }
    }

    @Test
    fun testComicsScannedInAShopAreAddedOnceHomeAgain() = Longbox.run {
        // Given: in a shop, away from home
        val phone = roamingDevice()
        phone.network.isHome = false

        // When: two copies of a comic are scanned
        phone.app.scanAbsoluteBatman()
        phone.app.scanAbsoluteBatman()

        // Then: both wait on the phone…
        val waiting = phone.app.entries()
        assertEquals(2, waiting.size)
        assertTrue(waiting.all { it.isQueuedOnDevice })
        assertTrue(metron.requests.isEmpty())

        // …and reach the server, looked up, once home
        phone.network.isHome = true
        val library = phone.app.syncedLibrary()
        assertEquals(2, library.sumOf { it.copyCount })
        assertEquals(setOf(ABSOLUTE_BATMAN_ID), library.mapNotNull { it.comicBook?.id?.value }.toSet())
        assertEquals(2, device().syncedLibrary().sumOf { it.copyCount })
    }

    @Test
    fun testAnotherCopyOfAComicAlreadyHomeShowsAsOneMoreCopy() = Longbox.run {
        // Given: a comic in the library
        val phone = roamingDevice()
        phone.app.scanAbsoluteBatman()
        phone.app.syncedLibrary()

        // When: another copy is scanned away from home
        phone.network.isHome = false
        phone.app.scanAbsoluteBatman()

        // Then: one entry, with one more copy, until it's home
        assertEquals(listOf(2), phone.app.entries().map { it.copyCount })
        phone.network.isHome = true
        assertEquals(2, phone.app.syncedLibrary().sumOf { it.copyCount })
    }

    @Test
    fun testAnotherCopyScannedAwayIntoABoxGoesInThatBox() = Longbox.run {
        // Given: a comic in the library, not in a box yet
        val phone = roamingDevice()
        val box = assertIs<Result.Success<Container>>(phone.app.containerRepository.createContainer("Long Box 1", ContainerKind.LONG_BOX)).value
        phone.app.scanAbsoluteBatman()
        phone.app.syncedLibrary()

        // When: another copy is scanned into the box away from home
        phone.network.isHome = false
        phone.app.scanAbsoluteBatman(targetBox = box)

        // Then
        assertEquals(listOf(box.id), phone.app.entries().map { it.containerId })
    }

    @Test
    fun testAScanTakenBackBeforeItWasSentIsNeverSent() = Longbox.run {
        // Given: a scan waiting on the phone
        val phone = roamingDevice()
        phone.network.isHome = false
        val queued = phone.app.scanAbsoluteBatman()

        // When: it's removed before the phone gets home
        assertIs<Result.Success<Unit>>(phone.app.removeComicBookFromCollection(queued.id))
        phone.network.isHome = true
        phone.app.syncedLibrary()

        // Then: the server never heard of it
        assertEquals(emptyList(), phone.app.entries())
        assertEquals(emptyList(), device().syncedLibrary())
    }

    @Test
    fun testAComicRemovedAwayFromHomeIsRemovedOnceHome() = Longbox.run {
        // Given: a comic in the library
        val phone = roamingDevice()
        phone.app.scanAbsoluteBatman()
        val entry = phone.app.syncedLibrary().single()

        // When: it's removed while away
        phone.network.isHome = false
        assertIs<Result.Success<Unit>>(phone.app.removeComicBookFromCollection(entry.id))

        // Then: gone on the phone straight away, and from the account once home
        assertEquals(emptyList(), phone.app.entries())
        phone.network.isHome = true
        assertEquals(emptyList(), phone.app.syncedLibrary())
        assertEquals(emptyList(), device().syncedLibrary())
    }

    @Test
    fun testAComicRemovedOnBothDevicesIsNotAnError() = Longbox.run {
        // Given: a comic on two devices
        val phone = roamingDevice()
        val desktop = device()
        phone.app.scanAbsoluteBatman()
        val entry = phone.app.syncedLibrary().single()

        // When: the phone removes it away from home, and the desktop removes it at home meanwhile
        phone.network.isHome = false
        phone.app.removeComicBookFromCollection(entry.id)
        desktop.collectionRepository.refreshComicBookCollection()
        assertIs<Result.Success<Unit>>(desktop.removeComicBookFromCollection(entry.id))
        phone.network.isHome = true

        // Then: the phone's replay finds it already gone, and counts that as done
        assertIs<Result.Success<Unit>>(phone.app.syncRepository.syncNow())
        assertEquals(emptyList(), phone.app.syncedLibrary())
    }

    @Test
    fun testAScanIntoABoxDeletedMeanwhileIsDroppedRatherThanRetriedForever() = Longbox.run {
        // Given: a box, which the phone scans into while away, and which the desktop deletes meanwhile
        val phone = roamingDevice()
        val desktop = device()
        val box = assertIs<Result.Success<Container>>(phone.app.containerRepository.createContainer("Long Box 1", ContainerKind.LONG_BOX)).value
        phone.network.isHome = false
        phone.app.scanAbsoluteBatman(targetBox = box)
        desktop.containerRepository.refreshContainers()
        assertIs<Result.Success<Unit>>(desktop.containerRepository.deleteContainer(box.id))

        // When
        phone.network.isHome = true
        phone.app.syncRepository.syncNow()

        // Then: the outbox is empty, so the next replay doesn't send it again
        val pending = eventually { phone.app.entries().takeIf { entries -> entries.none { it.isQueuedOnDevice } } }
        assertFalse(pending.any { it.isQueuedOnDevice })
    }

    @Test
    fun testAComicAndItsCreatorOpenedAtHomeStillOpenAwayFromHome() = Longbox.run {
        // Given: a comic in the library, opened at home along with its writer
        val phone = roamingDevice()
        phone.app.scanAbsoluteBatman()
        phone.app.syncedLibrary()
        assertIs<Result.Success<*>>(phone.app.lookupComicBookCreatorInCatalog(ComicBookCreatorId(FakeMetron.WRITER_ID)))

        // When: they're opened again in a shop
        phone.network.isHome = false
        val comic = phone.app.lookupComicBookInCatalog(ComicBookId(ABSOLUTE_BATMAN_ID))
        val writer = phone.app.lookupComicBookCreatorInCatalog(ComicBookCreatorId(FakeMetron.WRITER_ID))

        // Then: both come from what the phone kept
        assertEquals("Absolute Batman", assertIs<Result.Success<com.guturner.longbox.domain.collecting.entities.ComicBook>>(comic).value.series.name)
        assertEquals("Scott Snyder", assertIs<Result.Success<com.guturner.longbox.domain.crediting.entities.ComicBookCreator>>(writer).value.name)
    }

    @Test
    fun testAComicNeverOpenedCannotBeOpenedAwayFromHome() = Longbox.run {
        // Given
        val phone = roamingDevice()
        phone.network.isHome = false

        // When
        val comic = phone.app.lookupComicBookInCatalog(ComicBookId(ABSOLUTE_BATMAN_ID))

        // Then
        assertEquals(Result.Failure(ApplicationError.Offline), comic)
    }

    @Test
    fun testAnAppOpenedAgainIsStillSignedInAtHomeAndAway() = Longbox.run {
        // Given: signed in once on this device
        val first = roamingDevice()

        // When: the app starts again with the tokens it kept, at home and then away
        val atHome = roamingDevice(tokens = first.tokens, signIn = false)
        val away = roamingDevice(tokens = first.tokens, signIn = false).apply { network.isHome = false }

        // Then
        assertTrue(atHome.app.sessionRepository.restoreSession())
        assertTrue(away.app.sessionRepository.restoreSession())
    }

    @Test
    fun testAnAppThatNeverSignedInIsNotSignedIn() = Longbox.run {
        // When
        val restored = roamingDevice(signIn = false).app.sessionRepository.restoreSession()

        // Then
        assertFalse(restored)
    }

    @Test
    fun testSigningInAwayFromHomeSaysTheServerIsOutOfReach() = Longbox.run {
        // Given
        val phone = roamingDevice(signIn = false)
        phone.network.isHome = false

        // When
        val result = phone.app.sessionRepository.signInWithGoogle(googleToken(OWNER))

        // Then
        assertEquals(Result.Failure(ApplicationError.Offline), result)
    }

    @Test
    fun testAnAccountOffTheAllowListCannotSignIn() = Longbox.run {
        // When
        val result = roamingDevice(signIn = false).app.sessionRepository.signInWithGoogle(googleToken("stranger@example.com"))

        // Then
        assertEquals(Result.Failure(ApplicationError.Unauthorized), result)
    }
}
