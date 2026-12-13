package com.guturner.longbox.server.sorting.services

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSortField
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortLevel
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.entities.StoryArcAliases
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.server.Fixtures
import com.guturner.longbox.server.MockContainerStore
import com.guturner.longbox.server.collecting.services.ContainerContentsListener
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** FEAT-37: keeping an unnamed container's name in step with what's in it. */
class ContainerAutoNamerTest {

    private val userId = UUID.randomUUID()
    private val otherUserId = UUID.randomUUID()
    private val store = MockContainerStore()
    private val namer = ContainerAutoNamer(store) { owner -> store.entries.values.filter { owner == userId }.toList() }

    private val Container.uuid: UUID get() = UUID.fromString(id.value)

    private suspend fun givenAutoNamedBox(): Container = store.insert(userId, UUID.randomUUID(), "New Short Box", ContainerKind.SHORT_BOX, autoNamed = true)

    /** One resolved comic per title, filed in [container]; returns their ids. */
    private fun givenComicsIn(
        container: Container,
        vararg titles: String,
    ): List<UUID> = titles.mapIndexed { index, title ->
        val id = UUID.randomUUID()
        val comic = Fixtures.comicBook(index.toLong() + 1).let {
            it.copy(series = it.series.copy(id = ComicBookSeriesId(index.toLong() + 100), name = title, sortName = title))
        }
        store.entries[id] = Fixtures.comicBookCollectionEntry(id, state = ComicBookCollectionEntryLifecycleState.IN_BOX)
            .copy(comicBook = comic, containerId = container.id, containerName = container.name)
        id
    }

    private fun nameOf(container: Container) = store.containers.getValue(container.uuid).name

    @Test
    fun testRefreshRenamesAnAutoNamedContainerFromItsTitles() = runTest {
        // Given
        val box = givenAutoNamedBox()
        givenComicsIn(box, "Suicide Squad", "Batman")

        // When
        namer.refresh(userId, box.uuid)

        // Then
        assertEquals("BATMA-SUISQ", nameOf(box))
    }

    @Test
    fun testRefreshLeavesATypedNameAlone() = runTest {
        // Given
        val box = store.givenContainer(userId, "Keepers", ContainerKind.SHORT_BOX)
        givenComicsIn(box, "Batman")

        // When
        namer.refresh(userId, box.uuid)

        // Then
        assertEquals("Keepers", nameOf(box))
    }

    @Test
    fun testRefreshGoesBackToThePlaceholderWhenTheLastTitleLeaves() = runTest {
        // Given: named from its one comic, which is then taken out
        val box = givenAutoNamedBox()
        val (only) = givenComicsIn(box, "Batman")
        namer.refresh(userId, box.uuid)
        store.entries.remove(only)

        // When
        namer.refresh(userId, box.uuid)

        // Then
        assertEquals("New Short Box", nameOf(box))
    }

    @Test
    fun testRefreshOfNothingOrSomeoneElsesContainerDoesNothing() = runTest {
        // Given
        val box = givenAutoNamedBox()
        givenComicsIn(box, "Batman")

        // When
        namer.refresh(userId, null)
        namer.refresh(otherUserId, box.uuid)

        // Then
        assertEquals("New Short Box", nameOf(box))
    }

    @Test
    fun testRefreshNeverFails() = runTest {
        // Given: the database refuses the rename
        val box = givenAutoNamedBox()
        givenComicsIn(box, "Batman")
        store.writeFailure = IllegalStateException("connection reset")

        // When: no exception, so the move or removal that asked still succeeds
        namer.refresh(userId, box.uuid)

        // Then
        assertEquals("New Short Box", nameOf(box))
    }

    @Test
    fun testRefreshContainerOfRenamesTheComicsContainer() = runTest {
        // Given
        val box = givenAutoNamedBox()
        val (batman) = givenComicsIn(box, "Batman")

        // When
        namer.refreshContainerOf(batman)
        namer.refreshContainerOf(UUID.randomUUID())

        // Then
        assertEquals("BATMA", nameOf(box))
    }

    @Test
    fun testContainerOfChecksTheOwnerAndSurvivesFailures() = runTest {
        // Given
        val box = givenAutoNamedBox()
        val (batman) = givenComicsIn(box, "Batman")

        // Then
        assertEquals(box.uuid, namer.containerOf(userId, batman))
        assertNull(namer.containerOf(otherUserId, batman))
        assertNull(namer.containerOf(userId, UUID.randomUUID()))

        // When: the lookup fails
        store.containerOfFailure = IllegalStateException("connection reset")

        // Then: as if it weren't in one, and nothing renamed
        assertNull(namer.containerOf(userId, batman))
        namer.refreshContainerOf(batman)
        assertEquals("New Short Box", nameOf(box))
    }

    @Test
    fun testABoxSortedByArcAliasIsNamedInThatOrder() = runTest {
        // Given: Batman's arc is called "Zeta", after Suicide Squad's (FEAT-46)
        val box = givenAutoNamedBox()
        val (batman, squad) = givenComicsIn(box, "Batman", "Suicide Squad")
        val absolutePower = StoryArcRef(StoryArcId(500), "Absolute Power")
        val knightfall = StoryArcRef(StoryArcId(42), "Knightfall")
        store.entries[batman] = store.entries.getValue(batman).let { it.copy(comicBook = it.comicBook?.copy(storyArcs = listOf(absolutePower))) }
        store.entries[squad] = store.entries.getValue(squad).let { it.copy(comicBook = it.comicBook?.copy(storyArcs = listOf(knightfall))) }
        val byAlias = ComicBookCollectionSortSpec(listOf(ComicBookCollectionSortLevel(ComicBookCollectionSortField.EVENT_ALIAS)))
        val sorted = store.containers.getValue(box.uuid).copy(entrySort = byAlias)
        val aliases = StoryArcAliases.of(listOf(UserStoryArc(UserStoryArcId("ap"), "Absolute Power", catalogId = absolutePower.id, alias = "Zeta")))
        val withAliases = ContainerAutoNamer(store, { aliases }) { store.entries.values.toList() }

        // When / Then
        assertEquals("SUISQ-BATMA", withAliases.nameFor(userId, sorted))
        assertEquals("BATMA-SUISQ", namer.nameFor(userId, sorted))
    }

    @Test
    fun testRenameOnlyWritesWhenTheNameChanges() = runTest {
        // Given: already called what its titles say
        val box = store.insert(userId, UUID.randomUUID(), "BATMA", ContainerKind.SHORT_BOX, autoNamed = true)
        givenComicsIn(box, "Batman")
        store.writeFailure = IllegalStateException("would fail if written")

        // When / Then: no write, so no failure
        assertEquals("BATMA", namer.rename(userId, box).name)
    }

    @Test
    fun testWorksAsTheListenerCollectingAndScanningTalkTo() = runTest {
        // Given: seen only through the interface collecting declares, so it never depends on sorting
        val listener: ContainerContentsListener = namer
        val box = givenAutoNamedBox()
        val (batman, _) = givenComicsIn(box, "Batman", "Suicide Squad")

        // When: the catalog resolves a comic, then one is removed
        listener.entryChanged(batman)
        val renamedOnResolve = nameOf(box)
        assertEquals(box.uuid, listener.containerOf(userId, batman))
        store.entries.remove(batman)
        listener.contentsChanged(userId, box.uuid)

        // Then
        assertEquals("BATMA-SUISQ", renamedOnResolve)
        assertEquals("SUISQ", nameOf(box))
    }

    @Test
    fun testCancellationIsNotSwallowedWhileRenaming() = runTest {
        // Given: the rename is cancelled (the request went away), not failed
        val box = givenAutoNamedBox()
        givenComicsIn(box, "Batman")
        store.writeFailure = CancellationException("request cancelled")

        // When / Then: database errors are only logged, but cancellation must still stop the caller
        assertFailsWith<CancellationException> { namer.refresh(userId, box.uuid) }
    }

    @Test
    fun testCancellationIsNotSwallowedWhileFindingTheContainer() = runTest {
        // Given
        val box = givenAutoNamedBox()
        val (batman) = givenComicsIn(box, "Batman")
        store.containerOfFailure = CancellationException("request cancelled")

        // When / Then
        assertFailsWith<CancellationException> { namer.containerOf(userId, batman) }
        assertFailsWith<CancellationException> { namer.refreshContainerOf(batman) }
    }
}
