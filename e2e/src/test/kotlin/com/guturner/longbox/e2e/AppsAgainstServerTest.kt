package com.guturner.longbox.e2e

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.scanning.results.ComicBookOwnership
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.e2e.Longbox.Companion.ABSOLUTE_BATMAN_ADD_ON
import com.guturner.longbox.e2e.Longbox.Companion.ABSOLUTE_BATMAN_ID
import com.guturner.longbox.e2e.Longbox.Companion.ABSOLUTE_BATMAN_UPC
import com.guturner.longbox.e2e.Longbox.Companion.FRIEND
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * What a person does with Longbox, from the apps' side, against the real server: each step goes through the same
 * use cases, outbox and cache an app uses, over HTTP to every route, service and table. Every change is made on one
 * device and checked on another, because everything a user keeps is kept per account, on the server.
 */
class AppsAgainstServerTest {
    private suspend fun AppClient.entries(): List<ComicBookCollectionEntry> = collectionRepository.observeComicBookCollectionEntries().first()

    /** This device's library once the server has looked every scan up and the device has caught up. */
    private suspend fun AppClient.lookedUpLibrary(): List<ComicBookCollectionEntry> = eventually {
        collectionRepository.refreshComicBookCollection()
        entries().takeIf { entries ->
            entries.isNotEmpty() && entries.none { it.state == ComicBookCollectionEntryLifecycleState.PENDING || it.isQueuedOnDevice }
        }
    }

    private suspend fun AppClient.scanAbsoluteBatman() =
        assertIs<Result.Success<ComicBookCollectionEntry>>(queueComicBookScan(ABSOLUTE_BATMAN_UPC, ABSOLUTE_BATMAN_ADD_ON)).value

    @Test
    fun testAScanIsQueuedOnTheDeviceThenLookedUpByTheServer() = Longbox.run {
        // Given
        val phone = device()

        // When: a comic is scanned
        val queued = phone.scanAbsoluteBatman()

        // Then: it's in the library straight away, waiting, and then comes back from the server looked up in Metron
        assertEquals(ComicBookCollectionEntryLifecycleState.PENDING, queued.state)
        val entry = phone.lookedUpLibrary().single()
        assertEquals(ComicBookCollectionEntryLifecycleState.IN_STACK, entry.state)
        assertEquals(ABSOLUTE_BATMAN_ID, entry.comicBook?.id?.value)
        assertEquals("Absolute Batman", entry.comicBook?.series?.name)
    }

    @Test
    fun testAComicScannedOnThePhoneShowsAsOwnedOnTheDesktop() = Longbox.run {
        // Given: a comic scanned on the phone
        val phone = device()
        phone.scanAbsoluteBatman()
        phone.lookedUpLibrary()

        // When: the desktop app opens, and "Already in collection?" is checked in a shop
        val desktop = device()
        val library = desktop.lookedUpLibrary()

        // Then
        assertEquals(ABSOLUTE_BATMAN_ID, library.single().comicBook?.id?.value)
        val ownership = assertIs<ComicBookOwnership.Owned>(desktop.checkComicBookOwnership(ABSOLUTE_BATMAN_UPC, ABSOLUTE_BATMAN_ADD_ON))
        assertEquals(library, ownership.copies)
    }

    @Test
    fun testRemovingAComicOnOneDeviceRemovesItFromTheOthers() = Longbox.run {
        // Given: the same comic on two devices
        val phone = device()
        val desktop = device()
        phone.scanAbsoluteBatman()
        val entry = phone.lookedUpLibrary().single()
        desktop.lookedUpLibrary()

        // When
        assertIs<Result.Success<Unit>>(phone.removeComicBookFromCollection(entry.id))

        // Then
        val emptied = eventually {
            desktop.collectionRepository.refreshComicBookCollection()
            desktop.entries().takeIf { it.isEmpty() }
        }
        assertEquals(emptyList(), emptied)
    }

    @Test
    fun testABoxMadeOnOneDeviceHoldsTheComicOnTheOther() = Longbox.run {
        // Given
        val phone = device()
        val desktop = device()
        phone.scanAbsoluteBatman()
        val entry = phone.lookedUpLibrary().single()

        // When: a box is made for the comic on the phone
        val boxId = assertIs<Result.Success<Container>>(phone.containerRepository.createContainer("1.1 - Court of Owls", ContainerKind.SHORT_BOX)).value.id
        assertIs<Result.Success<*>>(phone.containerRepository.moveComicBookCollectionEntryToContainer(entry.id, boxId))

        // Then: the desktop has the box, with the comic in it
        assertIs<Result.Success<Unit>>(desktop.containerRepository.refreshContainers())
        val boxes = desktop.containerRepository.observeContainers().first()
        assertEquals(listOf("1.1 - Court of Owls"), boxes.map { it.name })
        val moved = desktop.lookedUpLibrary().single()
        assertEquals(boxId, moved.containerId)
        assertEquals(ComicBookCollectionEntryLifecycleState.IN_BOX, moved.state)
    }

    @Test
    fun testThePullListFollowsTheAccount() = Longbox.run {
        // Given
        val phone = device()
        val desktop = device()

        // When: a publisher is pulled on the phone
        phone.pullList.addToPullList(PullListEntry.ByPublisher("DC Comics"))

        // Then
        eventually {
            desktop.pullList.refreshPullList()
            desktop.pullList.observePullList().first().takeIf { it.isNotEmpty() }
        }.let { assertEquals(listOf<PullListEntry>(PullListEntry.ByPublisher("DC Comics")), it) }
    }

    @Test
    fun testStoryArcsFollowTheAccount() = Longbox.run {
        // Given
        val phone = device()
        val desktop = device()

        // When
        assertIs<Result.Success<*>>(phone.userStoryArcRepository.createArc(UserStoryArcDraft("Court of Owls", alias = "1.1 - Court of Owls")))

        // Then
        assertIs<Result.Success<Unit>>(desktop.userStoryArcRepository.refreshArcs())
        val arc = desktop.userStoryArcRepository.observeArcs().first().single()
        assertEquals("Court of Owls", arc.name)
        assertEquals("1.1 - Court of Owls", arc.alias)
    }

    @Test
    fun testEachAccountKeepsItsOwnLibrary() = Longbox.run {
        // Given
        val mine = device()
        mine.scanAbsoluteBatman()
        mine.lookedUpLibrary()

        // When
        val theirs = device(FRIEND)
        assertIs<Result.Success<Unit>>(theirs.collectionRepository.refreshComicBookCollection())

        // Then
        assertEquals(emptyList(), theirs.entries())
    }

    @Test
    fun testAnExpiredAccessTokenIsRefreshedWithoutSigningOut() = Longbox.run(accessTokenTtlSeconds = 3) {
        // Given: signed in, then left long enough for the access token to expire
        val phone = device()
        withContext(Dispatchers.Default) { delay(3_500) }

        // When
        val refreshed = phone.collectionRepository.refreshComicBookCollection()

        // Then: the client traded its refresh token for new ones, and the request went through
        assertIs<Result.Success<Unit>>(refreshed)
    }

    @Test
    fun testAfterSigningOutTheServerRefusesTheOldSession() = Longbox.run {
        // Given: signed in, while the app's background sync may be refreshing tokens (which once outlived sign-out)
        val phone = device()

        // When
        phone.sessionRepository.signOut()

        // Then
        val refused = phone.collectionRepository.refreshComicBookCollection()
        assertIs<Result.Failure>(refused)
        assertEquals(ApplicationError.Unauthorized, refused.error)
    }
}
