package com.guturner.longbox.server.sorting.services

import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.sorting.constants.ComicBookDividerColor
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookDivider
import com.guturner.longbox.server.MockContainerStore
import com.guturner.longbox.server.collecting.services.ContainerContentsListener
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** FEAT-47: a divider left past the end of a box as comics leave moves to the end. */
class DividerFitterTest {

    private val userId = UUID.randomUUID()
    private val store = MockContainerStore()
    private val fitter: ContainerContentsListener = DividerFitter(store)

    @Test
    fun testComicsLeavingABoxFitItsDividers() = runTest {
        // Given: an empty box with a divider left at 5
        val box = store.givenContainer(userId, "Event Box", ContainerKind.SHORT_BOX)
        val uuid = UUID.fromString(box.id.value)
        store.containers[uuid] = box.copy(dividers = listOf(ComicBookDivider(ComicBookDividerId("d"), "", ComicBookDividerColor.BLACK, 5)))

        // When
        fitter.contentsChanged(userId, uuid)
        fitter.contentsChanged(userId, null)

        // Then
        assertEquals(0, store.containers.getValue(uuid).dividers.single().position)
        assertEquals(listOf(userId to uuid), store.fits)
    }

    @Test
    fun testAFailureIsOnlyLogged() = runTest {
        // Given
        store.writeFailure = IllegalStateException("database down")
        store.containerOfFailure = IllegalStateException("database down")

        // When / Then: nothing thrown
        fitter.contentsChanged(userId, UUID.randomUUID())
        assertNull(fitter.containerOf(userId, UUID.randomUUID()))
    }

    @Test
    fun testCancellationIsNotSwallowed() = runTest {
        // Given
        store.writeFailure = CancellationException("cancelled")

        // When / Then
        assertFailsWith<CancellationException> { fitter.contentsChanged(userId, UUID.randomUUID()) }
    }

    @Test
    fun testContainerOfIsTheOwnersOnly() = runTest {
        // Given
        val box = store.givenContainer(userId, "Event Box", ContainerKind.SHORT_BOX)
        store.givenEntriesIn(box, 1)
        val entryId = store.entries.keys.single()

        // Then
        assertEquals(UUID.fromString(box.id.value), fitter.containerOf(userId, entryId))
        assertNull(fitter.containerOf(UUID.randomUUID(), entryId))
        fitter.entryChanged(entryId)
        assertTrue(store.fits.isEmpty())
    }
}
