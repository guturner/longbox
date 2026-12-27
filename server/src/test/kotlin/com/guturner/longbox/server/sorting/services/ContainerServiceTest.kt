package com.guturner.longbox.server.sorting.services

import com.guturner.longbox.contract.sorting.dtos.EntrySortLevelDto
import com.guturner.longbox.contract.sorting.mappers.ContainerMapper
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.labeling.constants.ContainerLabelLogo
import com.guturner.longbox.domain.labeling.constants.ContainerLabelTextPosition
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ComicBookDividerColor
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.ComicBookDivider
import com.guturner.longbox.domain.sorting.entities.ComicBookDividerDraft
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.server.FakeContainerStore
import com.guturner.longbox.server.Fixtures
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

    private val store = FakeContainerStore()
    private val entryEvents = RecordingEventPublisher()
    private val containerEvents = RecordingContainerEventPublisher()
    private val service = ContainerService(store, entryEvents, containerEvents, now = { now }, listEntries = { store.collection.list(it) })

    private val batmanLabel = ContainerLabel(ContainerLabelLogo.BATMAN, "BATMAN", ContainerLabelTextPosition.ABOVE, showInQr = true)

    private val Container.uuid: UUID get() = UUID.fromString(id.value)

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
    fun testCreateWithBlankNameNamesItself() = runTest {
        // When: left unnamed (FEAT-37)
        val result = service.create(userId, "   ", ContainerKind.SHORT_BOX)

        // Then: no titles inside yet, so the placeholder until it's resorted
        val container = assertIs<Result.Success<Container>>(result).value
        assertEquals("New Short Box", container.name)
        assertTrue(container.isAutoNamed)
        assertEquals("New Short Box", assertIs<ContainerEvent.Created>(containerEvents.recorded.single()).name)
    }

    @Test
    fun testCreateAcceptsHundredCharacterNameButNotMore() = runTest {
        // When
        val atLimit = service.create(userId, "a".repeat(100), ContainerKind.STACK)
        val overLimit = service.create(userId, "a".repeat(101), ContainerKind.STACK)

        // Then
        assertIs<Result.Success<Container>>(atLimit)
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Names can be up to 100 characters.")), overLimit)
    }

    @Test
    fun testDatabaseFailuresAreReportedAndNothingIsAnnounced() = runTest {
        // Given
        val box = store.givenContainer(userId, "Short Box 1", ContainerKind.SHORT_BOX)
        store.writeFailure = IllegalStateException("connection reset")
        store.librarySortFailure = IllegalStateException("connection reset")

        // When
        val results = listOf(
            service.create(userId, "My Stack", ContainerKind.STACK),
            service.rename(userId, box.uuid, "New Name"),
            service.reorderContainers(userId, listOf(box.uuid)),
            service.updateLayout(userId, listOf(box.uuid)),
            service.updateEntrySort(userId, box.uuid, ComicBookCollectionSortSpec()),
            service.librarySort(userId),
            service.updateLibrarySort(userId, ComicBookCollectionSortSpec()),
            service.updateLabel(userId, box.uuid, batmanLabel),
            service.addDivider(userId, box.uuid, divider(), position = 0),
        )

        // Then: no event for a change that didn't happen
        results.forEach { assertEquals(Result.Failure(ApplicationError.Unexpected("connection reset")), it) }
        assertTrue(containerEvents.recorded.isEmpty())
    }

    @Test
    fun testRenameContainerPublishesRenamedEvent() = runTest {
        // Given
        val container = store.givenContainer(userId, "Old Name", ContainerKind.SHORT_BOX)

        // When
        val result = service.rename(userId, container.uuid, "  New Name ")

        // Then
        assertEquals("New Name", assertIs<Result.Success<Container>>(result).value.name)
        assertEquals(1, containerEvents.recorded.size)
        val event = assertIs<ContainerEvent.Renamed>(containerEvents.recorded[0])
        assertEquals("Old Name", event.oldName)
        assertEquals("New Name", event.newName)
    }

    @Test
    fun testRenameToBlankNamesItFromTheTitlesInside() = runTest {
        // Given: a named box of Batman … Suicide Squad
        val container = store.givenContainer(userId, "Old Name", ContainerKind.SHORT_BOX)
        givenComicsIn(container, "Suicide Squad", "Batman")

        // When: the name is cleared (FEAT-37)
        val result = service.rename(userId, container.uuid, "")

        // Then: first and last titles in the box's order
        val renamed = assertIs<Result.Success<Container>>(result).value
        assertEquals("BATMA-SUISQ", renamed.name)
        assertTrue(renamed.isAutoNamed)
        assertEquals("BATMA-SUISQ", assertIs<ContainerEvent.Renamed>(containerEvents.recorded.single()).newName)
    }

    @Test
    fun testRenameToBlankWithNoTitlesYetTakesThePlaceholder() = runTest {
        // Given: only a scan the catalog hasn't resolved
        val container = store.givenContainer(userId, "Old Name", ContainerKind.LONG_BOX)
        store.givenEntriesIn(container, 1)

        // When
        val renamed = assertIs<Result.Success<Container>>(service.rename(userId, container.uuid, " ")).value

        // Then
        assertEquals("New Long Box", renamed.name)
        assertTrue(renamed.isAutoNamed)
    }

    @Test
    fun testTypingANameStopsAutoNaming() = runTest {
        // Given
        val container = assertIs<Result.Success<Container>>(service.create(userId, "", ContainerKind.SHORT_BOX)).value
        givenComicsIn(container, "Batman")

        // When: named by hand, then resorted
        service.rename(userId, container.uuid, "Bat Box")
        val resorted = service.updateEntrySort(userId, container.uuid, listOf(EntrySortLevelDto("TITLE", ascending = false)).asSort())

        // Then: the typed name stays
        val updated = assertIs<Result.Success<Container>>(resorted).value
        assertEquals("Bat Box", updated.name)
        assertEquals(false, updated.isAutoNamed)
    }

    @Test
    fun testResortRenamesAnAutoNamedContainer() = runTest {
        // Given: an unnamed box of Batman … Suicide Squad, other boxes' comics and an unresolved scan around it
        val container = assertIs<Result.Success<Container>>(service.create(userId, "", ContainerKind.SHORT_BOX)).value
        givenComicsIn(container, "Batman", "Legion of Super Heroes", "Suicide Squad")
        store.givenEntriesIn(container, 1)
        givenComicsIn(store.givenContainer(userId, "Elsewhere"), "Aquaman")

        // When: sorted by title, A to Z, then Z to A
        val ascending = service.updateEntrySort(userId, container.uuid, listOf(EntrySortLevelDto("TITLE")).asSort())
        val descending = service.updateEntrySort(userId, container.uuid, listOf(EntrySortLevelDto("TITLE", ascending = false)).asSort())

        // Then: the unresolved scan and the other box don't count
        assertEquals("BATMA-SUISQ", assertIs<Result.Success<Container>>(ascending).value.name)
        val last = assertIs<Result.Success<Container>>(descending).value
        assertEquals("SUISQ-BATMA", last.name)
        assertTrue(last.isAutoNamed)
        assertEquals("SUISQ-BATMA", store.containers.getValue(container.uuid).name)
    }

    @Test
    fun testResortKeepsTheNameWhenItWouldNotChange() = runTest {
        // Given: one title only, already named from it
        val container = assertIs<Result.Success<Container>>(service.create(userId, "", ContainerKind.SHORT_BOX)).value
        givenComicsIn(container, "Batman")
        service.updateEntrySort(userId, container.uuid, listOf(EntrySortLevelDto("TITLE")).asSort())

        // When
        val again = service.updateEntrySort(userId, container.uuid, ComicBookCollectionSortSpec())

        // Then: one title, so just its abbreviation
        assertEquals("BATMA", assertIs<Result.Success<Container>>(again).value.name)
    }

    @Test
    fun testMovingAComicRenamesBothBoxes() = runTest {
        // Given: two unnamed boxes, Batman … Suicide Squad and Aquaman
        val from = assertIs<Result.Success<Container>>(service.create(userId, "", ContainerKind.SHORT_BOX)).value
        val to = assertIs<Result.Success<Container>>(service.create(userId, "", ContainerKind.SHORT_BOX)).value
        val (_, suicideSquad) = givenComicsIn(from, "Batman", "Suicide Squad")
        givenComicsIn(to, "Aquaman")

        // When: Suicide Squad moves over (FEAT-37)
        val moved = service.moveComicBookCollectionEntry(userId, suicideSquad, to.uuid)

        // Then: each named from what it holds now
        assertIs<Result.Success<ComicBookCollectionEntry>>(moved)
        assertEquals("BATMA", store.containers.getValue(from.uuid).name)
        assertEquals("AQUAM-SUISQ", store.containers.getValue(to.uuid).name)
    }

    @Test
    fun testMovingAComicIntoTheBoxItIsAlreadyInRenamesItOnce() = runTest {
        // Given: an unnamed box not yet named from its comics
        val box = assertIs<Result.Success<Container>>(service.create(userId, "", ContainerKind.SHORT_BOX)).value
        val (batman) = givenComicsIn(box, "Batman")

        // When: moved to where it already is
        val moved = service.moveComicBookCollectionEntry(userId, batman, box.uuid)

        // Then: still there, and named from it
        assertIs<Result.Success<ComicBookCollectionEntry>>(moved)
        assertEquals("BATMA", store.containers.getValue(box.uuid).name)
        assertEquals(box.id, store.collection.find(userId, batman)?.containerId)
    }

    @Test
    fun testMovingIntoAFullBoxRenamesNothing() = runTest {
        // Given: an unnamed short box already holding 150
        val from = assertIs<Result.Success<Container>>(service.create(userId, "", ContainerKind.SHORT_BOX)).value
        val full = store.givenContainer(userId, "Full", ContainerKind.SHORT_BOX)
        store.givenEntriesIn(full, 150)
        val (batman) = givenComicsIn(from, "Batman")

        // When
        val moved = service.moveComicBookCollectionEntry(userId, batman, full.uuid)

        // Then: refused, and the box it stayed in keeps its name
        assertIs<Result.Failure>(moved)
        assertEquals("New Short Box", store.containers.getValue(from.uuid).name)
    }

    @Test
    fun testTakingAComicOutRenamesTheBox() = runTest {
        // Given
        val box = assertIs<Result.Success<Container>>(service.create(userId, "", ContainerKind.SHORT_BOX)).value
        val (batman, _) = givenComicsIn(box, "Batman", "Suicide Squad")
        service.updateEntrySort(userId, box.uuid, ComicBookCollectionSortSpec())
        assertEquals("BATMA-SUISQ", store.containers.getValue(box.uuid).name)

        // When
        val removed = service.removeComicBookCollectionEntryFromContainer(userId, batman)

        // Then
        assertIs<Result.Success<ComicBookCollectionEntry>>(removed)
        assertEquals("SUISQ", store.containers.getValue(box.uuid).name)
    }

    /** One resolved comic per title, filed in [container]; returns their ids. */
    private fun givenComicsIn(
        container: Container,
        vararg titles: String,
    ): List<UUID> = titles.mapIndexed { index, title ->
        val comic = Fixtures.comicBook(index.toLong() + 1).let {
            it.copy(series = it.series.copy(id = ComicBookSeriesId(index.toLong() + 100), name = title, sortName = title))
        }
        store.givenEntryIn(container, comic)
    }

    @Test
    fun testRenameCannotTouchAnotherUsersContainer() = runTest {
        // Given
        val theirs = store.givenContainer(otherUserId, "Theirs")

        // When
        val result = service.rename(userId, theirs.uuid, "Mine now")

        // Then: indistinguishable from a missing container, and unchanged for its owner
        assertEquals(Result.Failure(ApplicationError.NotFound), result)
        assertEquals("Theirs", store.containers.getValue(theirs.uuid).name)
        assertTrue(containerEvents.recorded.isEmpty())
    }

    @Test
    fun testUpdateLayoutRejectsAContainerInTwoSlots() = runTest {
        // Given
        val a = store.givenContainer(userId, "A")

        // When
        val result = service.updateLayout(userId, listOf(a.uuid, a.uuid))

        // Then
        assertEquals(Result.Failure(ApplicationError.InvalidInput("A container can only sit in one spot on the shelves.")), result)
        assertEquals(1, store.containers.getValue(a.uuid).sortOrder)
    }

    @Test
    fun testUpdateLayoutRejectsAnOversizedGrid() = runTest {
        // When
        val result = service.updateLayout(userId, List(MAX_SHELF_SLOTS + 1) { null })

        // Then
        assertEquals(Result.Failure(ApplicationError.InvalidInput("That shelf layout is too big.")), result)
    }

    @Test
    fun testUpdateLayoutOnlyIfUnarrangedLeavesArrangedShelvesAlone() = runTest {
        // Given — already arranged out of creation order on another device
        val a = store.givenContainer(userId, "A", sortOrder = 2)
        val b = store.givenContainer(userId, "B", sortOrder = 1)

        // When
        val result = service.updateLayout(userId, listOf(a.uuid, b.uuid), onlyIfUnarranged = true)

        // Then
        assertIs<Result.Success<List<Container>>>(result)
        assertEquals(2, store.containers.getValue(a.uuid).sortOrder)
        assertEquals(1, store.containers.getValue(b.uuid).sortOrder)
    }

    @Test
    fun testUpdateEntrySortRejectsMoreThanThreeLevels() = runTest {
        // Given
        val box = store.givenContainer(userId, "Box", ContainerKind.LONG_BOX)
        val levels = listOf("TITLE", "ISSUE_NUMBER", "WRITER", "ARTIST").map { EntrySortLevelDto(it) }

        // When
        val result = service.updateEntrySort(userId, box.uuid, levels.asSort())

        // Then
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Sort by up to 3 different fields.")), result)
    }

    @Test
    fun testUpdateEntrySortRejectsTheSameFieldTwice() = runTest {
        // Given
        val box = store.givenContainer(userId, "Box", ContainerKind.LONG_BOX)

        // When
        val result = service.updateEntrySort(userId, box.uuid, listOf(EntrySortLevelDto("TITLE"), EntrySortLevelDto("TITLE", ascending = false)).asSort())

        // Then
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Sort by up to 3 different fields.")), result)
    }

    @Test
    fun testUpdateEntrySortOfAContainerThatIsNotTheUsersIsNotFound() = runTest {
        // Given
        val theirs = store.givenContainer(UUID.randomUUID(), "Their Box", ContainerKind.LONG_BOX)

        // Then
        assertEquals(Result.Failure(ApplicationError.NotFound), service.updateEntrySort(userId, theirs.uuid, ComicBookCollectionSortSpec()))
    }

    @Test
    fun testUpdateLibrarySortRefusesWhatABoxsOrderRefuses() = runTest {
        // When
        val tooMany = service.updateLibrarySort(userId, listOf("TITLE", "ISSUE_NUMBER", "WRITER", "ARTIST").map { EntrySortLevelDto(it) }.asSort())
        val twice = service.updateLibrarySort(userId, listOf(EntrySortLevelDto("TITLE"), EntrySortLevelDto("TITLE", ascending = false)).asSort())

        // Then
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Sort by up to 3 different fields.")), tooMany)
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Sort by up to 3 different fields.")), twice)
        assertEquals(ComicBookCollectionSortSpec(), store.librarySort(userId))
    }

    @Test
    fun testUpdateLabelOnAContainerThatIsNotTheUsersIsNotFound() = runTest {
        // Given
        val theirs = store.givenContainer(otherUserId, "Theirs")

        // When / Then
        assertEquals(Result.Failure(ApplicationError.NotFound), service.updateLabel(userId, theirs.uuid, batmanLabel))
        assertNull(store.containers.getValue(theirs.uuid).label)
    }

    @Test
    fun testDeleteContainerPublishesDeletedEvent() = runTest {
        // Given
        val container = store.givenContainer(userId, "To Delete")

        // When
        val result = service.delete(userId, container.uuid)

        // Then
        assertIs<Result.Success<*>>(result)
        assertTrue(store.list(userId).isEmpty())
        assertEquals(1, containerEvents.recorded.size)
        val event = assertIs<ContainerEvent.Deleted>(containerEvents.recorded[0])
        assertEquals(container.uuid, event.containerId)
    }

    @Test
    fun testDeleteCannotRemoveAnotherUsersContainer() = runTest {
        // Given
        val theirs = store.givenContainer(otherUserId, "Theirs")

        // When
        val result = service.delete(userId, theirs.uuid)

        // Then
        assertEquals(Result.Failure(ApplicationError.NotFound), result)
        assertTrue(theirs.uuid in store.containers)
        assertTrue(containerEvents.recorded.isEmpty())
    }

    @Test
    fun testMoveEntryPublishesMovedToContainerEvent() = runTest {
        // Given
        val box = store.givenContainer(userId, "Physical Box", ContainerKind.LONG_BOX)
        val entryId = store.collection.givenEntry(userId)

        // When
        val result = service.moveComicBookCollectionEntry(userId, entryId, box.uuid)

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
        val entryId = store.collection.givenEntry(userId)

        // When
        val result = service.moveComicBookCollectionEntry(userId, entryId, box.uuid)

        // Then: refused with a reason the client can show, and nothing moved
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Short Box 1 is full (150 comics). Pick another container.")), result)
        assertNull(store.collection.find(userId, entryId)?.containerId)
        assertTrue(entryEvents.recorded.isEmpty())
    }

    @Test
    fun testMoveAnotherUsersEntryReturnsNotFound() = runTest {
        // Given: the box is the user's, but the comic isn't
        val theirs = store.collection.givenEntry(otherUserId)
        val box = store.givenContainer(userId, "Long Box 1", ContainerKind.LONG_BOX)

        // When
        val result = service.moveComicBookCollectionEntry(userId, theirs, box.uuid)

        // Then
        assertEquals(Result.Failure(ApplicationError.NotFound), result)
        assertTrue(entryEvents.recorded.isEmpty())
    }

    @Test
    fun testMoveEntryIntoAnotherUsersContainerReturnsNotFound() = runTest {
        // Given
        val theirs = store.givenContainer(otherUserId, "Theirs", ContainerKind.LONG_BOX)

        // When
        val result = service.moveComicBookCollectionEntry(userId, store.collection.givenEntry(userId), theirs.uuid)

        // Then
        assertEquals(Result.Failure(ApplicationError.NotFound), result)
        assertTrue(entryEvents.recorded.isEmpty())
    }

    @Test
    fun testRemoveFromContainerPublishesRemovedFromContainerEvent() = runTest {
        // Given
        val entryId = store.givenEntryIn(store.givenContainer(userId, "Long Box 1", ContainerKind.LONG_BOX), Fixtures.comicBook(1))
        store.collection.markResolved(entryId, issueId = 1, ownedCoverName = null)

        // When
        val result = service.removeComicBookCollectionEntryFromContainer(userId, entryId)

        // Then: back in the unsorted stack
        val entry = assertIs<Result.Success<ComicBookCollectionEntry>>(result).value
        assertNull(entry.containerId)
        assertEquals(ComicBookCollectionEntryLifecycleState.IN_STACK, entry.state)
        assertEquals(1, entryEvents.recorded.size)
        val event = assertIs<ComicBookCollectionEntryEvent.RemovedFromContainer>(entryEvents.recorded[0])
        assertEquals(entryId, event.entryId)
    }

    @Test
    fun testRemoveUnknownEntryFromContainerReturnsNotFound() = runTest {
        // When
        val result = service.removeComicBookCollectionEntryFromContainer(userId, UUID.randomUUID())

        // Then
        assertEquals(Result.Failure(ApplicationError.NotFound), result)
        assertTrue(entryEvents.recorded.isEmpty())
    }

    private fun Result<Container>.box() = assertIs<Result.Success<Container>>(this).value

    private fun divider(
        title: String = "",
        color: ComicBookDividerColor = ComicBookDividerColor.BLACK,
    ) = ComicBookDividerDraft(title, color)

    @Test
    fun testADividerIsAddedChangedMovedAndTakenOut() = runTest {
        // Given (FEAT-47)
        val box = store.givenContainer(userId, "Event Box", ContainerKind.SHORT_BOX)
        store.givenEntriesIn(box, 4)

        // When
        val added = service.addDivider(userId, box.uuid, divider(" 1.1 Owls ", ComicBookDividerColor.PINK), position = 2).box()
        val id = UUID.fromString(added.dividers.single().id.value)
        val changed = service.updateDivider(userId, box.uuid, id, divider("1.2 Joker", ComicBookDividerColor.GREEN)).box()
        val moved = service.moveDivider(userId, box.uuid, id, 4).box()
        val removed = service.removeDivider(userId, box.uuid, id).box()

        // Then: trimmed, and its place kept when it's changed
        assertEquals(ComicBookDivider(ComicBookDividerId(id.toString()), "1.1 Owls", ComicBookDividerColor.PINK, 2), added.dividers.single())
        assertEquals(ComicBookDivider(ComicBookDividerId(id.toString()), "1.2 Joker", ComicBookDividerColor.GREEN, 2), changed.dividers.single())
        assertEquals(4, moved.dividers.single().position)
        assertTrue(removed.dividers.isEmpty())
    }

    @Test
    fun testADividerIsCheckedLikeTheApp() = runTest {
        // Given
        val box = store.givenContainer(userId, "Event Box", ContainerKind.SHORT_BOX)
        val invalid = { message: String -> Result.Failure(ApplicationError.InvalidInput(message)) }

        // Then
        assertEquals(invalid("Divider titles are up to 12 characters."), service.addDivider(userId, box.uuid, divider("1.1 - Court of Owls"), 0))
        assertEquals(invalid("That isn't a place in the box."), service.addDivider(userId, box.uuid, divider(), position = -1))
        assertEquals(invalid("That isn't a place in the box."), service.moveDivider(userId, box.uuid, UUID.randomUUID(), -1))
        assertTrue(store.containers.getValue(box.uuid).dividers.isEmpty())
    }

    @Test
    fun testFullBoxesStacksAndOtherPeoplesBoxesTakeNoDivider() = runTest {
        // Given
        val full = store.givenContainer(userId, "Full", ContainerKind.SHORT_BOX)
        store.givenEntriesIn(full, 150)
        val stack = store.givenContainer(userId, "To Read", ContainerKind.STACK)
        val theirs = store.givenContainer(otherUserId, "Theirs", ContainerKind.SHORT_BOX)

        // Then
        val invalid = { message: String -> Result.Failure(ApplicationError.InvalidInput(message)) }
        assertEquals(invalid("Full is full, so there's no room for a divider."), service.addDivider(userId, full.uuid, divider(), 0))
        assertEquals(invalid("Dividers go in boxes, not stacks."), service.addDivider(userId, stack.uuid, divider(), 0))
        assertEquals(Result.Failure(ApplicationError.NotFound), service.addDivider(userId, theirs.uuid, divider(), 0))
        assertEquals(Result.Failure(ApplicationError.NotFound), service.updateDivider(userId, full.uuid, UUID.randomUUID(), divider()))
    }

    @Test
    fun testComicsLeavingABoxFitItsDividers() = runTest {
        // Given: two comics in a box and a divider after them
        val box = store.givenContainer(userId, "Event Box", ContainerKind.SHORT_BOX)
        val stack = store.givenContainer(userId, "To Read", ContainerKind.STACK)
        val (batman, squad) = givenComicsIn(box, "Batman", "Suicide Squad")
        service.addDivider(userId, box.uuid, divider(), position = 2)

        // When: one moves to a stack, the other comes out of its container
        service.moveComicBookCollectionEntry(userId, batman, stack.uuid)
        service.removeComicBookCollectionEntryFromContainer(userId, squad)

        // Then: the divider is back at the front, the only thing left
        assertEquals(0, store.containers.getValue(box.uuid).dividers.single().position)
    }
}

/** The levels as the routes hand them on: the domain's sort, read with the contract's mapper. */
private fun List<EntrySortLevelDto>.asSort(): ComicBookCollectionSortSpec = ContainerMapper.asEntrySort(this)
