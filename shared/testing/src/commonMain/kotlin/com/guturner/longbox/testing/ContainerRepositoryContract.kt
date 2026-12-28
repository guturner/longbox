package com.guturner.longbox.testing

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.labeling.constants.ContainerLabelLogo
import com.guturner.longbox.domain.labeling.constants.ContainerLabelTextPosition
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSortField
import com.guturner.longbox.domain.sorting.constants.ComicBookDividerColor
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortLevel
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.ComicBookDividerDraft
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What a [ContainerRepository] does, whether it's one of the fakes the use case, view model and screen tests use or the
 * real one against the real server (`BoxesAgainstServerTest` in `:e2e`). A rule a fake is relied on for goes here
 * first, and then every one of them has to keep it.
 */
abstract class ContainerRepositoryContract {

    /** An account with no containers yet, seen from one of its devices. */
    interface Account {
        val containers: ContainerRepository

        /** Adds a comic to the collection, looked up and in no container. */
        suspend fun givenComic(): ComicBookCollectionEntryId

        /** The collection, freshly fetched. */
        suspend fun comics(): List<ComicBookCollectionEntry>

        /** The containers as another of the account's devices finds them. A fake is the account, so it's its own other device. */
        suspend fun onAnotherDevice(): ContainerRepository = containers
    }

    /** Runs [test] on a fresh account. */
    protected abstract fun onAnAccount(test: suspend Account.() -> Unit): TestResult

    private suspend fun Account.given(
        name: String,
        kind: ContainerKind = ContainerKind.SHORT_BOX,
    ): Container = assertIs<Result.Success<Container>>(containers.createContainer(name, kind)).value

    private suspend fun ContainerRepository.shown(): List<Container> = observeContainers().first()

    /** What another device shows once it has refreshed. */
    private suspend fun Account.shownElsewhere(): List<Container> = onAnotherDevice().also { assertIs<Result.Success<Unit>>(it.refreshContainers()) }.shown()

    private fun Result<Container>.box(): Container = assertIs<Result.Success<Container>>(this).value

    @Test
    fun testARenamedContainerIsRenamedEverywhere() = onAnAccount {
        // Given
        val box = given("Long Box 1", ContainerKind.LONG_BOX)
        assertEquals(listOf("Long Box 1" to ContainerKind.LONG_BOX), containers.shown().map { it.name to it.kind })

        // When
        val renamed = containers.renameContainer(box.id, "1.2 - Death of the Family").box()

        // Then
        assertEquals("1.2 - Death of the Family", renamed.name)
        assertEquals(listOf("1.2 - Death of the Family"), containers.shown().map { it.name })
        assertEquals(listOf("1.2 - Death of the Family"), shownElsewhere().map { it.name })
        assertEquals(Result.Failure(ApplicationError.NotFound), containers.renameContainer(MISSING, "Nowhere"))
    }

    @Test
    fun testALabelIsKeptAndCanBeTakenOff() = onAnAccount {
        // Given
        val box = given("DC")
        val label = ContainerLabel(ContainerLabelLogo.DC, text = "Bat-books", textPosition = ContainerLabelTextPosition.BELOW, showInQr = false)

        // When
        assertEquals(label, containers.updateContainerLabel(box.id, label).box().label)
        val elsewhere = shownElsewhere().single().label
        containers.updateContainerLabel(box.id, null)

        // Then
        assertEquals(label, elsewhere)
        assertNull(containers.shown().single().label)
        assertNull(shownElsewhere().single().label)
    }

    @Test
    fun testReorderedContainersComeInThatOrder() = onAnAccount {
        // Given
        val (a, b, c) = listOf("A", "B", "C").map { given(it) }

        // When
        assertIs<Result.Success<Unit>>(containers.reorderContainers(listOf(c.id, a.id, b.id)))

        // Then
        assertEquals(listOf("C", "A", "B"), containers.shown().map { it.name })
        assertEquals(listOf("C", "A", "B"), shownElsewhere().sortedBy { it.sortOrder }.map { it.name })
    }

    @Test
    fun testTheShelfLayoutIsKeptGapsAndAll() = onAnAccount {
        // Given
        val a = given("A")
        val b = given("B")
        val layout = listOf(b.id.value, null, a.id.value)

        // When
        containers.updateContainerSlotMap(layout)

        // Then
        assertEquals(layout, containers.observeContainerSlotMap().first())
        assertEquals(layout, onAnotherDevice().also { it.refreshContainers() }.observeContainerSlotMap().first())
    }

    @Test
    fun testHowAContainerIsSortedIsKept() = onAnAccount {
        // Given
        val box = given("Events")
        val sort = ComicBookCollectionSortSpec(listOf(ComicBookCollectionSortLevel(ComicBookCollectionSortField.TITLE, ascending = false)))

        // When
        assertEquals(sort, containers.updateContainerEntrySort(box.id, sort).box().entrySort)

        // Then
        assertEquals(sort, shownElsewhere().single().entrySort)
    }

    @Test
    fun testHowTheWholeLibraryIsSortedIsKept() = onAnAccount {
        // Given: the default until one's chosen
        assertEquals(ComicBookCollectionSortSpec(), containers.observeLibrarySort().first())
        val sort = ComicBookCollectionSortSpec(listOf(ComicBookCollectionSortLevel(ComicBookCollectionSortField.TITLE)))

        // When
        assertIs<Result.Success<Unit>>(containers.updateLibrarySort(sort))

        // Then
        assertEquals(sort, containers.observeLibrarySort().first())
        assertEquals(sort, onAnotherDevice().also { it.refreshContainers() }.observeLibrarySort().first())
    }

    @Test
    fun testDividersAreAddedChangedMovedAndTakenOut() = onAnAccount {
        // Given: a box with a comic in it
        val box = given("1.1 - Court of Owls")
        containers.moveComicBookCollectionEntryToContainer(givenComic(), box.id)
        comics()

        // When: a divider goes in before the comic, another takes its place, and the first is changed and moved to the end
        val prelude = containers.addDivider(box.id, ComicBookDividerDraft("Prelude"), position = 0).box().dividers.single()
        val both = containers.addDivider(box.id, ComicBookDividerDraft("Zero"), position = 0).box().dividers
        val changed = containers.updateDivider(box.id, prelude.id, ComicBookDividerDraft("Owls Night", ComicBookDividerColor.PINK)).box()
        val elsewhere = shownElsewhere().single().dividers
        val moved = containers.moveDivider(box.id, prelude.id, position = 9).box().dividers
        val left = containers.removeDivider(box.id, both.single { it.title == "Zero" }.id).box().dividers

        // Then: each has a place of its own, and none is past the end
        assertEquals("Prelude" to 0, prelude.title to prelude.position)
        assertEquals(mapOf("Zero" to 0, "Prelude" to 1), both.associate { it.title to it.position })
        assertEquals("Owls Night" to ComicBookDividerColor.PINK, changed.dividers.single { it.id == prelude.id }.let { it.title to it.color })
        assertEquals(changed.dividers.toSet(), elsewhere.toSet())
        assertEquals(mapOf("Zero" to 0, "Owls Night" to 2), moved.associate { it.title to it.position })
        assertEquals(listOf("Owls Night"), left.map { it.title })
    }

    @Test
    fun testAComicGoesInAContainerAndComesOutAgain() = onAnAccount {
        // Given
        val box = given("Long Box 1", ContainerKind.LONG_BOX)
        val comic = givenComic()

        // When: it's put in, then taken out
        assertEquals(
            box.id,
            assertIs<Result.Success<ComicBookCollectionEntry>>(containers.moveComicBookCollectionEntryToContainer(comic, box.id)).value.containerId,
        )
        val filed = comics().single()
        val counted = shownElsewhere().single().entryCount
        assertIs<Result.Success<ComicBookCollectionEntry>>(containers.removeComicBookCollectionEntryFromContainer(comic))
        val takenOut = comics().single()

        // Then
        assertEquals(box.id to ComicBookCollectionEntryLifecycleState.IN_BOX, filed.containerId to filed.state)
        assertEquals(1, counted)
        assertEquals(null to ComicBookCollectionEntryLifecycleState.IN_STACK, takenOut.containerId to takenOut.state)
        assertEquals(0, shownElsewhere().single().entryCount)
        assertEquals(Result.Failure(ApplicationError.NotFound), containers.moveComicBookCollectionEntryToContainer(comic, MISSING))
    }

    @Test
    fun testADeletedContainerIsGoneAndItsComicsAreNot() = onAnAccount {
        // Given
        val box = given("Spare")
        val comic = givenComic()
        containers.moveComicBookCollectionEntryToContainer(comic, box.id)
        comics()

        // When
        assertIs<Result.Success<Unit>>(containers.deleteContainer(box.id))

        // Then
        assertTrue(containers.shown().isEmpty())
        assertTrue(shownElsewhere().isEmpty())
        assertEquals(listOf(comic to null), comics().map { it.id to it.containerId })
        assertEquals(Result.Failure(ApplicationError.NotFound), containers.deleteContainer(box.id))
    }

    private companion object {
        val MISSING = ContainerId("00000000-0000-0000-0000-000000000000")
    }
}
