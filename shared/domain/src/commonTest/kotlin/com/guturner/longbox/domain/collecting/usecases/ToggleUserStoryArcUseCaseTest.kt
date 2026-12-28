package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcRef
import com.guturner.longbox.testing.FakeComicBookCollectionRepository
import com.guturner.longbox.testing.FakeUserStoryArcRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** FEAT-33: one tap attaches an arc to a comic or a selection, or detaches it. */
class ToggleUserStoryArcUseCaseTest {

    private val arc = UserStoryArcRef(UserStoryArcId("arc"), "Knightfall")
    private val collection = FakeComicBookCollectionRepository()
    private val arcs = FakeUserStoryArcRepository(collection, listOf(UserStoryArc(arc.id, arc.name)))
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

    /** The comics showing the arc, once the collection is fetched again. */
    private suspend fun comicsWithTheArc(): List<ComicBookCollectionEntryId> {
        collection.refreshComicBookCollection()
        return collection.entries.value.filter { arc in it.userStoryArcs }.map { it.id }
    }

    private fun ids(vararg id: String) = id.map(::ComicBookCollectionEntryId)

    @Test
    fun testAttachesToAComicWithoutIt() = runTest {
        // Given
        collection.entries.value = listOf(entry("a"))

        // When
        val result = toggle(arc.id, ids("a"))

        // Then
        assertEquals(Result.Success(Unit), result)
        assertEquals(ids("a"), comicsWithTheArc())
    }

    @Test
    fun testDetachesFromAComicWithIt() = runTest {
        // Given
        collection.entries.value = listOf(entry("a", withArc = true))

        // When
        toggle(arc.id, ids("a"))

        // Then
        assertTrue(comicsWithTheArc().isEmpty())
    }

    @Test
    fun testASelectionWhereSomeHaveItAttachesToTheRest() = runTest {
        // Given
        collection.entries.value = listOf(entry("a", withArc = true), entry("b"), entry("c"))

        // When
        toggle(arc.id, ids("a", "b", "c"))

        // Then
        assertEquals(ids("a", "b", "c"), comicsWithTheArc())
        assertTrue(collection.entries.value.all { it.userStoryArcs == listOf(arc) }) // and once each
    }

    @Test
    fun testASelectionWhereAllHaveItDetachesFromAll() = runTest {
        // Given
        collection.entries.value = listOf(entry("a", withArc = true), entry("b", withArc = true))

        // When
        val result = toggle(arc.id, ids("a", "b", "a"))

        // Then
        assertEquals(Result.Success(Unit), result)
        assertTrue(comicsWithTheArc().isEmpty())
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
        assertEquals(ids("a"), comicsWithTheArc())
    }

    @Test
    fun testComicsQueuedOnTheDeviceAreLeftOut() = runTest {
        // Given
        collection.entries.value = listOf(entry("a"), entry("local", queued = true))

        // When
        toggle(arc.id, ids("a", "local"))

        // Then
        assertEquals(ids("a"), comicsWithTheArc())
    }

    @Test
    fun testOnlyQueuedComicsIsRefused() = runTest {
        // Given
        collection.entries.value = listOf(entry("local", queued = true))

        // When
        val result = toggle(arc.id, ids("local"))

        // Then
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Arcs can be attached once the comic has synced.")), result)
        assertTrue(comicsWithTheArc().isEmpty())
    }

    @Test
    fun testAComicGoneMeanwhileIsLeftForTheServerToSkip() = runTest {
        // Given: picked, then removed on another device before the arc was
        collection.entries.value = listOf(entry("here"))

        // When
        val result = toggle(arc.id, ids("here", "gone"))

        // Then
        assertEquals(Result.Success(Unit), result)
        assertEquals(ids("here"), comicsWithTheArc())
    }
}
