package com.guturner.longbox.e2e

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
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
import com.guturner.longbox.e2e.Longbox.Companion.ABSOLUTE_BATMAN_ADD_ON
import com.guturner.longbox.e2e.Longbox.Companion.ABSOLUTE_BATMAN_UPC
import kotlinx.coroutines.flow.first
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** Boxes, stacks and the shelf, made and changed on one device and found the same on another (FEAT-37, FEAT-47, FIX-99). */
class BoxesAgainstServerTest {
    private suspend fun AppClient.box(
        name: String,
        kind: ContainerKind = ContainerKind.SHORT_BOX,
    ): Container = assertIs<Result.Success<Container>>(containerRepository.createContainer(name, kind)).value

    /** The account's boxes as another device finds them. */
    private suspend fun AppClient.boxesFromTheServer(): List<Container> {
        assertIs<Result.Success<Unit>>(containerRepository.refreshContainers())
        return containerRepository.observeContainers().first()
    }

    private suspend fun AppClient.lookedUpComic(): ComicBookCollectionEntry {
        assertIs<Result.Success<ComicBookCollectionEntry>>(queueComicBookScan(ABSOLUTE_BATMAN_UPC, ABSOLUTE_BATMAN_ADD_ON))
        return eventually {
            collectionRepository.refreshComicBookCollection()
            collectionRepository.observeComicBookCollectionEntries().first().singleOrNull()
                ?.takeIf { it.state != ComicBookCollectionEntryLifecycleState.PENDING && !it.isQueuedOnDevice }
        }
    }

    @Test
    fun testARenamedBoxIsRenamedEverywhere() = Longbox.run {
        // Given
        val phone = device()
        val box = phone.box("Long Box 1")

        // When
        val renamed = assertIs<Result.Success<Container>>(phone.containerRepository.renameContainer(box.id, "1.2 - Death of the Family")).value

        // Then
        assertEquals("1.2 - Death of the Family", renamed.name)
        assertEquals(listOf("1.2 - Death of the Family"), phone.containerRepository.observeContainers().first().map { it.name })
        assertEquals(listOf("1.2 - Death of the Family"), device().boxesFromTheServer().map { it.name })
    }

    @Test
    fun testABoxLabelIsKeptForTheAccountAndCanBeTakenOff() = Longbox.run {
        // Given
        val phone = device()
        val box = phone.box("DC")
        val label = ContainerLabel(ContainerLabelLogo.DC, text = "Bat-books", textPosition = ContainerLabelTextPosition.BELOW, showInQr = false)

        // When
        assertIs<Result.Success<Container>>(phone.containerRepository.updateContainerLabel(box.id, label))
        val onTheDesktop = device().boxesFromTheServer().single().label
        assertIs<Result.Success<Container>>(phone.containerRepository.updateContainerLabel(box.id, null))

        // Then
        assertEquals(label, onTheDesktop)
        assertNull(device().boxesFromTheServer().single().label)
    }

    @Test
    fun testBoxesReorderedOnOneDeviceComeInThatOrderOnAnother() = Longbox.run {
        // Given
        val phone = device()
        val first = phone.box("A")
        val second = phone.box("B")
        val third = phone.box("C")

        // When
        assertIs<Result.Success<Unit>>(phone.containerRepository.reorderContainers(listOf(third.id, first.id, second.id)))

        // Then
        assertEquals(listOf("C", "A", "B"), phone.containerRepository.observeContainers().first().map { it.name })
        assertEquals(listOf("C", "A", "B"), device().boxesFromTheServer().sortedBy { it.sortOrder }.map { it.name })
    }

    @Test
    fun testTheShelfLayoutFollowsTheAccount() = Longbox.run {
        // Given
        val phone = device()
        val first = phone.box("A")
        val second = phone.box("B")

        // When: the second box goes in the first slot, with a gap before the first
        phone.containerRepository.updateContainerSlotMap(listOf(second.id.value, null, first.id.value))

        // Then
        val desktop = device()
        desktop.boxesFromTheServer()
        assertEquals(listOf(second.id.value, null, first.id.value), desktop.containerRepository.observeContainerSlotMap().first())
    }

    @Test
    fun testHowABoxIsSortedFollowsTheAccount() = Longbox.run {
        // Given
        val phone = device()
        val box = phone.box("Events")
        val sort = ComicBookCollectionSortSpec(listOf(ComicBookCollectionSortLevel(ComicBookCollectionSortField.TITLE, ascending = false)))

        // When
        assertIs<Result.Success<Container>>(phone.containerRepository.updateContainerEntrySort(box.id, sort))

        // Then
        assertEquals(sort, device().boxesFromTheServer().single().entrySort)
    }

    @Test
    fun testHowTheWholeLibraryIsSortedFollowsTheAccount() = Longbox.run {
        // Given
        val phone = device()
        val sort = ComicBookCollectionSortSpec(listOf(ComicBookCollectionSortLevel(ComicBookCollectionSortField.TITLE)))

        // When
        assertIs<Result.Success<Unit>>(phone.containerRepository.updateLibrarySort(sort))

        // Then
        val desktop = device()
        desktop.boxesFromTheServer()
        assertEquals(sort, desktop.containerRepository.observeLibrarySort().first())
    }

    @Test
    fun testDividersAreAddedChangedMovedAndRemoved() = Longbox.run {
        // Given: a box with a comic in it
        val phone = device()
        val box = phone.box("1.1 - Court of Owls")
        val comic = phone.lookedUpComic()
        assertIs<Result.Success<ComicBookCollectionEntry>>(phone.containerRepository.moveComicBookCollectionEntryToContainer(comic.id, box.id))

        // When: a divider goes in before the comic, is retitled and recoloured, moved after it, then taken out
        val added = assertIs<Result.Success<Container>>(phone.containerRepository.addDivider(box.id, ComicBookDividerDraft("Prelude"), position = 0)).value
        val divider = added.dividers.single()
        val changed = assertIs<Result.Success<Container>>(
            phone.containerRepository.updateDivider(box.id, divider.id, ComicBookDividerDraft("Owls Night", ComicBookDividerColor.entries.last())),
        ).value
        val onTheDesktop = device().boxesFromTheServer().single().dividers.single()
        val moved = assertIs<Result.Success<Container>>(phone.containerRepository.moveDivider(box.id, divider.id, position = 1)).value
        val removed = assertIs<Result.Success<Container>>(phone.containerRepository.removeDivider(box.id, divider.id)).value

        // Then
        assertEquals("Prelude", divider.title)
        assertEquals("Owls Night", changed.dividers.single().title)
        assertEquals(changed.dividers.single(), onTheDesktop)
        assertEquals(1, moved.dividers.single().position)
        assertEquals(emptyList(), removed.dividers)
    }

    @Test
    fun testAComicTakenOutOfItsBoxGoesBackToTheStack() = Longbox.run {
        // Given
        val phone = device()
        val box = phone.box("Long Box 1", ContainerKind.LONG_BOX)
        val comic = phone.lookedUpComic()
        phone.containerRepository.moveComicBookCollectionEntryToContainer(comic.id, box.id)

        // When
        assertIs<Result.Success<ComicBookCollectionEntry>>(phone.containerRepository.removeComicBookCollectionEntryFromContainer(comic.id))

        // Then
        val desktop = device()
        val entry = eventually {
            desktop.collectionRepository.refreshComicBookCollection()
            desktop.collectionRepository.observeComicBookCollectionEntries().first().singleOrNull()
        }
        assertNull(entry.containerId)
        assertEquals(ComicBookCollectionEntryLifecycleState.IN_STACK, entry.state)
    }

    @Test
    fun testADeletedBoxIsGoneEverywhere() = Longbox.run {
        // Given
        val phone = device()
        val box = phone.box("Spare")

        // When
        assertIs<Result.Success<Unit>>(phone.containerRepository.deleteContainer(box.id))

        // Then
        assertEquals(emptyList(), phone.containerRepository.observeContainers().first())
        assertEquals(emptyList(), device().boxesFromTheServer())
    }
}
