package com.guturner.longbox.server.sorting.services

import com.guturner.longbox.contract.sorting.dtos.EntrySortLevelDto
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.labeling.constants.ContainerLabelLogo
import com.guturner.longbox.domain.labeling.constants.ContainerLabelTextPosition
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSortField
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortLevel
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.server.MockContainerStore
import com.guturner.longbox.server.RecordingContainerEventPublisher
import com.guturner.longbox.server.RecordingEventPublisher
import com.guturner.longbox.server.collecting.events.ComicBookCollectionEntryEvent
import com.guturner.longbox.server.sorting.events.ContainerEvent
import kotlinx.coroutines.test.runTest
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ContainerServiceTest {

    private val userId = UUID.randomUUID()
    private val otherUserId = UUID.randomUUID()
    private val now = Instant.parse("2026-12-04T12:00:00Z")

    private val store = MockContainerStore()
    private val entryEvents = RecordingEventPublisher()
    private val containerEvents = RecordingContainerEventPublisher()
    private val service = ContainerService(store, entryEvents, containerEvents, now = { now })

    private val batmanLabel = ContainerLabel(ContainerLabelLogo.BATMAN, "BATMAN", ContainerLabelTextPosition.ABOVE, showInQr = true)

    private val Container.uuid: UUID get() = UUID.fromString(id.value)

    @Test
    fun testListReturnsOnlyCallersContainers() = runTest {
        // Given
        store.givenContainer(userId, "Mine")
        store.givenContainer(otherUserId, "Theirs")

        // When
        val containers = service.list(userId)

        // Then
        assertEquals(listOf("Mine"), containers.map { it.name })
    }

    @Test
    fun testCreateContainerPublishesCreatedEvent() = runTest {
        // When
        val result = service.create(userId, "My Stack", ContainerKind.STACK)

        // Then
        val container = assertIs<Result.Success<Container>>(result).value
        assertEquals(1, containerEvents.recorded.size)
        val event = assertIs<ContainerEvent.Created>(containerEvents.recorded[0])
        assertEquals(container.uuid, event.containerId)
        assertEquals("My Stack", event.name)
        assertEquals("STACK", event.kind)
        assertEquals(now, event.occurredAt)
    }

    @Test
    fun testCreateTrimsName() = runTest {
        // When
        val result = service.create(userId, "  Long Box 1  ", ContainerKind.LONG_BOX)

        // Then
        assertEquals("Long Box 1", assertIs<Result.Success<Container>>(result).value.name)
    }

    @Test
    fun testCreateRejectsBlankName() = runTest {
        // When
        val result = service.create(userId, "   ", ContainerKind.STACK)

        // Then: rejected before reaching the database
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Names must be 1 to 100 characters.")), result)
        assertTrue(store.containers.isEmpty())
        assertTrue(containerEvents.recorded.isEmpty())
    }

    @Test
    fun testCreateAcceptsHundredCharacterNameButNotMore() = runTest {
        // When
        val atLimit = service.create(userId, "a".repeat(100), ContainerKind.STACK)
        val overLimit = service.create(userId, "a".repeat(101), ContainerKind.STACK)

        // Then
        assertIs<Result.Success<Container>>(atLimit)
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Names must be 1 to 100 characters.")), overLimit)
    }

    @Test
    fun testCreateDatabaseFailureReturnsError() = runTest {
        // Given
        store.writeFailure = IllegalStateException("connection reset")

        // When
        val result = service.create(userId, "My Stack", ContainerKind.STACK)

        // Then: no Created event for a container that doesn't exist
        assertEquals(Result.Failure(ApplicationError.Unexpected("connection reset")), result)
        assertTrue(containerEvents.recorded.isEmpty())
    }

    @Test
    fun testRenameContainerPublishesRenamedEvent() = runTest {
        // Given
        val container = store.givenContainer(userId, "Old Name", ContainerKind.SHORT_BOX)

        // When
        val result = service.rename(userId, container.id.value, "  New Name ")

        // Then
        assertEquals("New Name", assertIs<Result.Success<Container>>(result).value.name)
        assertEquals(1, containerEvents.recorded.size)
        val event = assertIs<ContainerEvent.Renamed>(containerEvents.recorded[0])
        assertEquals("Old Name", event.oldName)
        assertEquals("New Name", event.newName)
    }

    @Test
    fun testRenameRejectsBlankName() = runTest {
        // Given
        val container = store.givenContainer(userId, "Old Name")

        // When
        val result = service.rename(userId, container.id.value, "")

        // Then
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Names must be 1 to 100 characters.")), result)
        assertEquals("Old Name", store.containers.getValue(container.uuid).name)
    }

    @Test
    fun testRenameMalformedIdReturnsNotFound() = runTest {
        // When
        val result = service.rename(userId, "not-a-uuid", "New Name")

        // Then
        assertEquals(Result.Failure(ApplicationError.NotFound), result)
    }

    @Test
    fun testRenameCannotTouchAnotherUsersContainer() = runTest {
        // Given
        val theirs = store.givenContainer(otherUserId, "Theirs")

        // When
        val result = service.rename(userId, theirs.id.value, "Mine now")

        // Then: indistinguishable from a missing container, and unchanged for its owner
        assertEquals(Result.Failure(ApplicationError.NotFound), result)
        assertEquals("Theirs", store.containers.getValue(theirs.uuid).name)
        assertTrue(containerEvents.recorded.isEmpty())
    }

    @Test
    fun testRenameDatabaseFailureReturnsError() = runTest {
        // Given
        val container = store.givenContainer(userId, "Old Name")
        store.writeFailure = IllegalStateException("connection reset")

        // When
        val result = service.rename(userId, container.id.value, "New Name")

        // Then
        assertEquals(Result.Failure(ApplicationError.Unexpected("connection reset")), result)
        assertTrue(containerEvents.recorded.isEmpty())
    }

    @Test
    fun testReorderContainers() = runTest {
        // Given
        val a = store.givenContainer(userId, "A")
        val b = store.givenContainer(userId, "B")

        // When
        val result = service.reorderContainers(userId, listOf(b.id.value, a.id.value))

        // Then: 1-based, in the order given
        assertIs<Result.Success<Unit>>(result)
        assertEquals(1, store.containers.getValue(b.uuid).sortOrder)
        assertEquals(2, store.containers.getValue(a.uuid).sortOrder)
    }

    @Test
    fun testReorderContainersRejectsMalformedIdWithoutReordering() = runTest {
        // Given
        val a = store.givenContainer(userId, "A")

        // When
        val result = service.reorderContainers(userId, listOf(a.id.value, "not-a-uuid"))

        // Then: all or nothing — a partial order would scramble the shelf
        assertEquals(Result.Failure(ApplicationError.InvalidInput("One of those containers no longer exists.")), result)
        assertTrue(store.reorders.isEmpty())
    }

    @Test
    fun testReorderContainersDatabaseFailureReturnsError() = runTest {
        // Given
        store.writeFailure = IllegalStateException("connection reset")

        // When
        val result = service.reorderContainers(userId, listOf(UUID.randomUUID().toString()))

        // Then
        assertEquals(Result.Failure(ApplicationError.Unexpected("connection reset")), result)
    }

    @Test
    fun testUpdateLayoutSavesSlotsForTheAccount() = runTest {
        // Given
        val a = store.givenContainer(userId, "A")
        val b = store.givenContainer(userId, "B")

        // When — b moves to the front, a drops to the second row
        val result = service.updateLayout(userId, listOf(b.id.value, null, null, null, null, a.id.value))

        // Then: 1-based slots, so the gap stays a gap on every device
        assertIs<Result.Success<List<Container>>>(result)
        assertEquals(listOf("B" to 1, "A" to 6), result.value.map { it.name to it.sortOrder })
    }

    @Test
    fun testUpdateLayoutRejectsMalformedIdWithoutSaving() = runTest {
        // Given
        val a = store.givenContainer(userId, "A")

        // When
        val result = service.updateLayout(userId, listOf(a.id.value, "not-a-uuid"))

        // Then
        assertEquals(Result.Failure(ApplicationError.InvalidInput("One of those containers no longer exists.")), result)
        assertTrue(store.layouts.isEmpty())
    }

    @Test
    fun testUpdateLayoutRejectsAContainerInTwoSlots() = runTest {
        // Given
        val a = store.givenContainer(userId, "A")

        // When
        val result = service.updateLayout(userId, listOf(a.id.value, a.id.value))

        // Then
        assertEquals(Result.Failure(ApplicationError.InvalidInput("A container can only sit in one spot on the shelves.")), result)
        assertTrue(store.layouts.isEmpty())
    }

    @Test
    fun testUpdateLayoutRejectsAnOversizedGrid() = runTest {
        // When
        val result = service.updateLayout(userId, List(MAX_SHELF_SLOTS + 1) { null })

        // Then
        assertEquals(Result.Failure(ApplicationError.InvalidInput("That shelf layout is too big.")), result)
        assertTrue(store.layouts.isEmpty())
    }

    @Test
    fun testUpdateLayoutCannotMoveAnotherUsersContainer() = runTest {
        // Given
        val theirs = store.givenContainer(otherUserId, "Theirs")

        // When
        val result = service.updateLayout(userId, listOf(null, null, theirs.id.value))

        // Then: their id counts as an empty slot
        assertIs<Result.Success<List<Container>>>(result)
        assertEquals(1, store.containers.getValue(theirs.uuid).sortOrder)
    }

    @Test
    fun testUpdateLayoutOnlyIfUnarrangedLeavesArrangedShelvesAlone() = runTest {
        // Given — already arranged out of creation order on another device
        val a = store.givenContainer(userId, "A", sortOrder = 2)
        val b = store.givenContainer(userId, "B", sortOrder = 1)

        // When
        val result = service.updateLayout(userId, listOf(a.id.value, b.id.value), onlyIfUnarranged = true)

        // Then
        assertIs<Result.Success<List<Container>>>(result)
        assertEquals(2, store.containers.getValue(a.uuid).sortOrder)
        assertEquals(1, store.containers.getValue(b.uuid).sortOrder)
    }

    @Test
    fun testUpdateLayoutOnlyIfUnarrangedSavesOverCreationOrder() = runTest {
        // Given
        val a = store.givenContainer(userId, "A")
        val b = store.givenContainer(userId, "B")

        // When
        service.updateLayout(userId, listOf(b.id.value, a.id.value), onlyIfUnarranged = true)

        // Then
        assertEquals(2, store.containers.getValue(a.uuid).sortOrder)
        assertEquals(1, store.containers.getValue(b.uuid).sortOrder)
    }

    @Test
    fun testUpdateLayoutDatabaseFailureReturnsError() = runTest {
        // Given
        store.writeFailure = IllegalStateException("connection reset")

        // When
        val result = service.updateLayout(userId, listOf(UUID.randomUUID().toString()))

        // Then
        assertEquals(Result.Failure(ApplicationError.Unexpected("connection reset")), result)
    }

    @Test
    fun testUpdateEntrySortSavesIt() = runTest {
        // Given
        val box = store.givenContainer(userId, "Box", ContainerKind.LONG_BOX)
        val levels = listOf(EntrySortLevelDto("TITLE"), EntrySortLevelDto("ISSUE_NUMBER", ascending = false))

        // When
        val result = service.updateEntrySort(userId, box.id.value, levels)

        // Then
        val expected = ComicBookCollectionSortSpec(
            listOf(
                ComicBookCollectionSortLevel(ComicBookCollectionSortField.TITLE),
                ComicBookCollectionSortLevel(ComicBookCollectionSortField.ISSUE_NUMBER, false),
            ),
        )
        assertEquals(expected, assertIs<Result.Success<Container>>(result).value.entrySort)
        assertEquals(expected, store.list(userId).single().entrySort)
    }

    @Test
    fun testUpdateEntrySortWithNoLevelsGoesBackToTheDefault() = runTest {
        // Given
        val box = store.givenContainer(userId, "Box", ContainerKind.LONG_BOX)
        service.updateEntrySort(userId, box.id.value, listOf(EntrySortLevelDto("TITLE")))

        // When
        val result = service.updateEntrySort(userId, box.id.value, emptyList())

        // Then
        assertEquals(ComicBookCollectionSortSpec(), assertIs<Result.Success<Container>>(result).value.entrySort)
    }

    @Test
    fun testUpdateEntrySortRejectsAnUnknownField() = runTest {
        // Given
        val box = store.givenContainer(userId, "Box", ContainerKind.LONG_BOX)

        // When
        val result = service.updateEntrySort(userId, box.id.value, listOf(EntrySortLevelDto("SHOE_SIZE")))

        // Then
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Unknown sort field.")), result)
    }

    @Test
    fun testUpdateEntrySortRejectsMoreThanThreeLevels() = runTest {
        // Given
        val box = store.givenContainer(userId, "Box", ContainerKind.LONG_BOX)
        val levels = listOf("TITLE", "ISSUE_NUMBER", "WRITER", "ARTIST").map { EntrySortLevelDto(it) }

        // When
        val result = service.updateEntrySort(userId, box.id.value, levels)

        // Then
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Sort by up to 3 different fields.")), result)
    }

    @Test
    fun testUpdateEntrySortRejectsTheSameFieldTwice() = runTest {
        // Given
        val box = store.givenContainer(userId, "Box", ContainerKind.LONG_BOX)

        // When
        val result = service.updateEntrySort(userId, box.id.value, listOf(EntrySortLevelDto("TITLE"), EntrySortLevelDto("TITLE", ascending = false)))

        // Then
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Sort by up to 3 different fields.")), result)
    }

    @Test
    fun testUpdateEntrySortOfAContainerThatIsNotTheUsersIsNotFound() = runTest {
        // Given
        val theirs = store.givenContainer(UUID.randomUUID(), "Their Box", ContainerKind.LONG_BOX)

        // Then
        assertEquals(Result.Failure(ApplicationError.NotFound), service.updateEntrySort(userId, theirs.id.value, emptyList()))
        assertEquals(Result.Failure(ApplicationError.NotFound), service.updateEntrySort(userId, "not-a-uuid", emptyList()))
    }

    @Test
    fun testUpdateEntrySortDatabaseFailureReturnsError() = runTest {
        // Given
        val box = store.givenContainer(userId, "Box", ContainerKind.LONG_BOX)
        store.writeFailure = IllegalStateException("connection reset")

        // When
        val result = service.updateEntrySort(userId, box.id.value, emptyList())

        // Then
        assertEquals(Result.Failure(ApplicationError.Unexpected("connection reset")), result)
    }

    @Test
    fun testUpdateLabel() = runTest {
        // Given
        val box = store.givenContainer(userId, "Box", ContainerKind.LONG_BOX)

        // When
        val result = service.updateLabel(userId, box.id.value, batmanLabel)

        // Then
        assertEquals(batmanLabel, assertIs<Result.Success<Container>>(result).value.label)
    }

    @Test
    fun testClearLabel() = runTest {
        // Given
        val box = store.givenContainer(userId, "Box", ContainerKind.LONG_BOX, label = batmanLabel)

        // When
        val result = service.updateLabel(userId, box.id.value, null)

        // Then
        assertNull(assertIs<Result.Success<Container>>(result).value.label)
    }

    @Test
    fun testUpdateLabelOnMissingOrMalformedIdReturnsNotFound() = runTest {
        // Given
        val theirs = store.givenContainer(otherUserId, "Theirs")

        // When / Then
        assertEquals(Result.Failure(ApplicationError.NotFound), service.updateLabel(userId, "not-a-uuid", batmanLabel))
        assertEquals(Result.Failure(ApplicationError.NotFound), service.updateLabel(userId, theirs.id.value, batmanLabel))
        assertNull(store.containers.getValue(theirs.uuid).label)
    }

    @Test
    fun testUpdateLabelDatabaseFailureReturnsError() = runTest {
        // Given
        val box = store.givenContainer(userId, "Box")
        store.writeFailure = IllegalStateException("connection reset")

        // When
        val result = service.updateLabel(userId, box.id.value, batmanLabel)

        // Then
        assertEquals(Result.Failure(ApplicationError.Unexpected("connection reset")), result)
    }

    @Test
    fun testDeleteContainerPublishesDeletedEvent() = runTest {
        // Given
        val container = store.givenContainer(userId, "To Delete")

        // When
        val result = service.delete(userId, container.id.value)

        // Then
        assertIs<Result.Success<*>>(result)
        assertTrue(store.containers.isEmpty())
        assertEquals(1, containerEvents.recorded.size)
        val event = assertIs<ContainerEvent.Deleted>(containerEvents.recorded[0])
        assertEquals(container.uuid, event.containerId)
    }

    @Test
    fun testDeleteMalformedIdReturnsNotFound() = runTest {
        // When
        val result = service.delete(userId, "not-a-uuid")

        // Then
        assertEquals(Result.Failure(ApplicationError.NotFound), result)
    }

    @Test
    fun testDeleteCannotRemoveAnotherUsersContainer() = runTest {
        // Given
        val theirs = store.givenContainer(otherUserId, "Theirs")

        // When
        val result = service.delete(userId, theirs.id.value)

        // Then
        assertEquals(Result.Failure(ApplicationError.NotFound), result)
        assertTrue(theirs.uuid in store.containers)
        assertTrue(containerEvents.recorded.isEmpty())
    }

    @Test
    fun testMoveEntryPublishesMovedToContainerEvent() = runTest {
        // Given
        val box = store.givenContainer(userId, "Physical Box", ContainerKind.LONG_BOX)
        val entryId = UUID.randomUUID()

        // When
        val result = service.moveComicBookCollectionEntry(userId, entryId.toString(), box.id.value)

        // Then: filed in the box
        val entry = assertIs<Result.Success<ComicBookCollectionEntry>>(result).value
        assertEquals(ComicBookCollectionEntryLifecycleState.IN_BOX, entry.state)
        assertEquals(ContainerId(box.id.value), entry.containerId)
        assertEquals(1, entryEvents.recorded.size)
        val event = assertIs<ComicBookCollectionEntryEvent.MovedToContainer>(entryEvents.recorded[0])
        assertEquals(entryId, event.entryId)
        assertEquals(box.uuid, event.containerId)
        assertEquals("LONG_BOX", event.containerKind, "The container's kind, not the entry's state")
    }

    @Test
    fun testMoveEntryIntoAFullBoxIsRefused() = runTest {
        // Given: 150 of 150
        val box = store.givenContainer(userId, "Short Box 1", ContainerKind.SHORT_BOX)
        store.givenEntriesIn(box, 150)
        val entryId = UUID.randomUUID()

        // When
        val result = service.moveComicBookCollectionEntry(userId, entryId.toString(), box.id.value)

        // Then: refused with a reason the client can show, and nothing moved
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Short Box 1 is full (150 comics). Pick another container.")), result)
        assertNull(store.entries[entryId])
        assertTrue(entryEvents.recorded.isEmpty())
    }

    @Test
    fun testMoveEntryIntoTheLastSlotOfABox() = runTest {
        // Given: 299 of 300
        val box = store.givenContainer(userId, "Long Box 1", ContainerKind.LONG_BOX)
        store.givenEntriesIn(box, 299)

        // When
        val result = service.moveComicBookCollectionEntry(userId, UUID.randomUUID().toString(), box.id.value)

        // Then
        assertEquals(box.id, assertIs<Result.Success<ComicBookCollectionEntry>>(result).value.containerId)
    }

    @Test
    fun testMoveEntryAlreadyInAFullBoxIsAllowed() = runTest {
        // Given: the comic is one of the 150 in the box
        val box = store.givenContainer(userId, "Short Box 1", ContainerKind.SHORT_BOX)
        store.givenEntriesIn(box, 150)
        val inBox = store.entries.keys.first()

        // When
        val result = service.moveComicBookCollectionEntry(userId, inBox.toString(), box.id.value)

        // Then: it doesn't count against itself
        assertIs<Result.Success<ComicBookCollectionEntry>>(result)
    }

    @Test
    fun testMoveEntryIntoAStackHasNoLimit() = runTest {
        // Given
        val stack = store.givenContainer(userId, "To Read", ContainerKind.STACK)
        store.givenEntriesIn(stack, 400)

        // When
        val result = service.moveComicBookCollectionEntry(userId, UUID.randomUUID().toString(), stack.id.value)

        // Then
        assertIs<Result.Success<ComicBookCollectionEntry>>(result)
    }

    @Test
    fun testMoveAnotherUsersEntryReturnsNotFound() = runTest {
        // Given: the box is the user's, but the comic isn't
        store.createMissingEntries = false
        val box = store.givenContainer(userId, "Long Box 1", ContainerKind.LONG_BOX)

        // When
        val result = service.moveComicBookCollectionEntry(userId, UUID.randomUUID().toString(), box.id.value)

        // Then
        assertEquals(Result.Failure(ApplicationError.NotFound), result)
        assertTrue(entryEvents.recorded.isEmpty())
    }

    @Test
    fun testMoveEntryIntoStackKeepsItInStack() = runTest {
        // Given
        val stack = store.givenContainer(userId, "To Read", ContainerKind.STACK)

        // When
        val result = service.moveComicBookCollectionEntry(userId, UUID.randomUUID().toString(), stack.id.value)

        // Then
        assertEquals(ComicBookCollectionEntryLifecycleState.IN_STACK, assertIs<Result.Success<ComicBookCollectionEntry>>(result).value.state)
        assertEquals("STACK", assertIs<ComicBookCollectionEntryEvent.MovedToContainer>(entryEvents.recorded.single()).containerKind)
    }

    @Test
    fun testMoveEntryWithMalformedIdsReturnsNotFound() = runTest {
        // Given
        val box = store.givenContainer(userId, "Box", ContainerKind.LONG_BOX)

        // When / Then
        assertEquals(Result.Failure(ApplicationError.NotFound), service.moveComicBookCollectionEntry(userId, "not-a-uuid", box.id.value))
        assertEquals(Result.Failure(ApplicationError.NotFound), service.moveComicBookCollectionEntry(userId, UUID.randomUUID().toString(), "not-a-uuid"))
        assertTrue(store.moves.isEmpty())
        assertTrue(entryEvents.recorded.isEmpty())
    }

    @Test
    fun testMoveEntryIntoAnotherUsersContainerReturnsNotFound() = runTest {
        // Given
        val theirs = store.givenContainer(otherUserId, "Theirs", ContainerKind.LONG_BOX)

        // When
        val result = service.moveComicBookCollectionEntry(userId, UUID.randomUUID().toString(), theirs.id.value)

        // Then
        assertEquals(Result.Failure(ApplicationError.NotFound), result)
        assertTrue(entryEvents.recorded.isEmpty())
    }

    @Test
    fun testRemoveFromContainerPublishesRemovedFromContainerEvent() = runTest {
        // Given
        val entryId = UUID.randomUUID()

        // When
        val result = service.removeComicBookCollectionEntryFromContainer(userId, entryId.toString())

        // Then: back in the unsorted stack
        val entry = assertIs<Result.Success<ComicBookCollectionEntry>>(result).value
        assertNull(entry.containerId)
        assertEquals(ComicBookCollectionEntryLifecycleState.IN_STACK, entry.state)
        assertEquals(1, entryEvents.recorded.size)
        val event = assertIs<ComicBookCollectionEntryEvent.RemovedFromContainer>(entryEvents.recorded[0])
        assertEquals(entryId, event.entryId)
    }

    @Test
    fun testRemoveFromContainerMalformedIdReturnsNotFound() = runTest {
        // When
        val result = service.removeComicBookCollectionEntryFromContainer(userId, "not-a-uuid")

        // Then
        assertEquals(Result.Failure(ApplicationError.NotFound), result)
        assertTrue(entryEvents.recorded.isEmpty())
    }

    @Test
    fun testRemoveUnknownEntryFromContainerReturnsNotFound() = runTest {
        // Given
        store.createMissingEntries = false

        // When
        val result = service.removeComicBookCollectionEntryFromContainer(userId, UUID.randomUUID().toString())

        // Then
        assertEquals(Result.Failure(ApplicationError.NotFound), result)
        assertTrue(entryEvents.recorded.isEmpty())
    }
}
