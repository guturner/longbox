package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.FakeComicBookCollectionRepository
import com.guturner.longbox.domain.FakeUserStoryArcRepository
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.entities.UserStoryArcRef
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** FEAT-33: one tap attaches an arc to a comic or a selection, or detaches it. */
class ToggleUserStoryArcUseCaseTest {

    private val arc = UserStoryArcRef(UserStoryArcId("arc"), "Knightfall")
    private val arcs = FakeUserStoryArcRepository()
    private val collection = FakeComicBookCollectionRepository()
    private val toggle = ToggleUserStoryArcUseCase(arcs, collection)

    private fun entry(
        id: String,
        withArc: Boolean = false,
        queued: Boolean = false,
    ) = ComicBookCollectionEntry(
        id = ComicBookCollectionEntryId(id),
        scannedBarcode = "000000000000",
        state = ComicBookCollectionEntryLifecycleState.IN_STACK,
        comicBook = null,
        ownedCoverName = null,
        addedAtEpochMillis = 0,
        isQueuedOnDevice = queued,
        userStoryArcs = if (withArc) listOf(arc) else emptyList(),
    )

    private fun ids(vararg id: String) = id.map(::ComicBookCollectionEntryId)

    @Test
    fun testAttachesToAComicWithoutIt() = runTest {
        // Given
        collection.entries.value = listOf(entry("a"))

        // When
        val result = toggle(arc.id, ids("a"))

        // Then
        assertEquals(Result.Success(Unit), result)
        assertEquals(listOf(arc.id to ids("a")), arcs.attached)
    }

    @Test
    fun testDetachesFromAComicWithIt() = runTest {
        // Given
        collection.entries.value = listOf(entry("a", withArc = true))

        // When
        toggle(arc.id, ids("a"))

        // Then
        assertEquals(listOf(arc.id to ComicBookCollectionEntryId("a")), arcs.detached)
        assertTrue(arcs.attached.isEmpty())
    }

    @Test
    fun testASelectionWhereSomeHaveItAttachesToTheRest() = runTest {
        // Given
        collection.entries.value = listOf(entry("a", withArc = true), entry("b"), entry("c"))

        // When
        toggle(arc.id, ids("a", "b", "c"))

        // Then
        assertEquals(listOf(arc.id to ids("b", "c")), arcs.attached)
        assertTrue(arcs.detached.isEmpty())
    }

    @Test
    fun testASelectionWhereAllHaveItDetachesFromAll() = runTest {
        // Given
        collection.entries.value = listOf(entry("a", withArc = true), entry("b", withArc = true))

        // When
        val result = toggle(arc.id, ids("a", "b", "a"))

        // Then: each comic once
        assertEquals(Result.Success(Unit), result)
        assertEquals(ids("a", "b"), arcs.detached.map { it.second })
    }

    @Test
    fun testADetachThatFailsIsReported() = runTest {
        // Given
        collection.entries.value = listOf(entry("a", withArc = true), entry("b", withArc = true))
        arcs.failingDetaches = ids("a").toSet()

        // When
        val result = toggle(arc.id, ids("a", "b"))

        // Then: the rest are still tried
        assertEquals(Result.Failure(ApplicationError.Offline), result)
        assertEquals(2, arcs.detached.size)
    }

    @Test
    fun testComicsQueuedOnTheDeviceAreLeftOut() = runTest {
        // Given
        collection.entries.value = listOf(entry("a"), entry("local", queued = true))

        // When
        toggle(arc.id, ids("a", "local"))

        // Then
        assertEquals(listOf(arc.id to ids("a")), arcs.attached)
    }

    @Test
    fun testOnlyQueuedComicsIsRefused() = runTest {
        // Given
        collection.entries.value = listOf(entry("local", queued = true))

        // When
        val result = toggle(arc.id, ids("local"))

        // Then
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Arcs can be attached once the comic has synced.")), result)
        assertTrue(arcs.attached.isEmpty())
    }

    @Test
    fun testAComicGoneMeanwhileIsLeftForTheServerToSkip() = runTest {
        // Given: picked, then removed on another device before the arc was
        collection.entries.value = listOf(entry("here"))

        // When
        toggle(arc.id, ids("here", "gone"))

        // Then
        assertEquals(listOf(arc.id to ids("here", "gone")), arcs.attached)
    }
}
