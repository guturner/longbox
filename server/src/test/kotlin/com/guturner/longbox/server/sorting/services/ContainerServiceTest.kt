package com.guturner.longbox.server.sorting.services

import com.guturner.longbox.contract.sorting.dtos.EntrySortLevelDto
import com.guturner.longbox.contract.sorting.dtos.SaveComicBookDividerRequest
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.labeling.constants.ContainerLabelLogo
import com.guturner.longbox.domain.labeling.constants.ContainerLabelTextPosition
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSortField
import com.guturner.longbox.domain.sorting.constants.ComicBookDividerColor
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortLevel
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.ComicBookDivider
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.entities.StoryArcAliases
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.server.Fixtures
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
    private val service = ContainerService(store, entryEvents, containerEvents, now = { now }, listEntries = { store.entries.values.toList() })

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
    fun testRenameToBlankNamesItFromTheTitlesInside() = runTest {
        // Given: a named box of Batman … Suicide Squad
        val container = store.givenContainer(userId, "Old Name", ContainerKind.SHORT_BOX)
        givenComicsIn(container, "Suicide Squad", "Batman")

        // When: the name is cleared (FEAT-37)
        val result = service.rename(userId, container.id.value, "")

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
        val renamed = assertIs<Result.Success<Container>>(service.rename(userId, container.id.value, " ")).value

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
        service.rename(userId, container.id.value, "Bat Box")
        val resorted = service.updateEntrySort(userId, container.id.value, listOf(EntrySortLevelDto("TITLE", ascending = false)))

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
        val ascending = service.updateEntrySort(userId, container.id.value, listOf(EntrySortLevelDto("TITLE")))
        val descending = service.updateEntrySort(userId, container.id.value, listOf(EntrySortLevelDto("TITLE", ascending = false)))

        // Then: the unresolved scan and the other box don't count
        assertEquals("BATMA-SUISQ", assertIs<Result.Success<Container>>(ascending).value.name)
        val last = assertIs<Result.Success<Container>>(descending).value
        assertEquals("SUISQ-BATMA", last.name)
        assertTrue(last.isAutoNamed)
        assertEquals("SUISQ-BATMA", store.containers.getValue(container.uuid).name)
    }

    @Test
    fun testResortByArcAliasNamesTheBoxInThatOrder() = runTest {
        // Given: Batman's arc is called "Zeta", which files after Suicide Squad's arc (FEAT-46)
        val absolutePower = StoryArcRef(StoryArcId(500), "Absolute Power")
        val knightfall = StoryArcRef(StoryArcId(42), "Knightfall")
        val aliases = StoryArcAliases.of(listOf(UserStoryArc(UserStoryArcId("ap"), "Absolute Power", catalogId = absolutePower.id, alias = "Zeta")))
        val withAliases = ContainerService(store, entryEvents, containerEvents, listEntries = { store.entries.values.toList() }, arcAliases = { aliases })
        val container = assertIs<Result.Success<Container>>(withAliases.create(userId, "", ContainerKind.SHORT_BOX)).value
        val (batman, squad) = givenComicsIn(container, "Batman", "Suicide Squad")
        store.entries[batman] = store.entries.getValue(batman).let { it.copy(comicBook = it.comicBook?.copy(storyArcs = listOf(absolutePower))) }
        store.entries[squad] = store.entries.getValue(squad).let { it.copy(comicBook = it.comicBook?.copy(storyArcs = listOf(knightfall))) }

        // When
        val sorted = withAliases.updateEntrySort(userId, container.id.value, listOf(EntrySortLevelDto("EVENT_ALIAS")))

        // Then
        assertEquals("SUISQ-BATMA", assertIs<Result.Success<Container>>(sorted).value.name)
    }

    @Test
    fun testResortKeepsTheNameWhenItWouldNotChange() = runTest {
        // Given: one title only, already named from it
        val container = assertIs<Result.Success<Container>>(service.create(userId, "", ContainerKind.SHORT_BOX)).value
        givenComicsIn(container, "Batman")
        service.updateEntrySort(userId, container.id.value, listOf(EntrySortLevelDto("TITLE")))

        // When
        val again = service.updateEntrySort(userId, container.id.value, emptyList())

        // Then: one title, so just its abbreviation
        assertEquals("BATMA", assertIs<Result.Success<Container>>(again).value.name)
    }

    @Test
    fun testTwoAutoNamedBoxesMayShareAName() = runTest {
        // When: two unnamed boxes, both still empty
        val first = service.create(userId, "", ContainerKind.SHORT_BOX)
        val second = service.create(userId, "", ContainerKind.SHORT_BOX)

        // Then
        assertEquals("New Short Box", assertIs<Result.Success<Container>>(first).value.name)
        assertEquals("New Short Box", assertIs<Result.Success<Container>>(second).value.name)
    }

    @Test
    fun testMovingAComicRenamesBothBoxes() = runTest {
        // Given: two unnamed boxes, Batman … Suicide Squad and Aquaman
        val from = assertIs<Result.Success<Container>>(service.create(userId, "", ContainerKind.SHORT_BOX)).value
        val to = assertIs<Result.Success<Container>>(service.create(userId, "", ContainerKind.SHORT_BOX)).value
        val (_, suicideSquad) = givenComicsIn(from, "Batman", "Suicide Squad")
        givenComicsIn(to, "Aquaman")

        // When: Suicide Squad moves over (FEAT-37)
        val moved = service.moveComicBookCollectionEntry(userId, suicideSquad.toString(), to.id.value)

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
        val moved = service.moveComicBookCollectionEntry(userId, batman.toString(), box.id.value)

        // Then: still there, and named from it
        assertIs<Result.Success<ComicBookCollectionEntry>>(moved)
        assertEquals("BATMA", store.containers.getValue(box.uuid).name)
        assertEquals(box.id, store.entries.getValue(batman).containerId)
    }

    @Test
    fun testMovingIntoAFullBoxRenamesNothing() = runTest {
        // Given: an unnamed short box already holding 150
        val from = assertIs<Result.Success<Container>>(service.create(userId, "", ContainerKind.SHORT_BOX)).value
        val full = store.givenContainer(userId, "Full", ContainerKind.SHORT_BOX)
        store.givenEntriesIn(full, 150)
        val (batman) = givenComicsIn(from, "Batman")

        // When
        val moved = service.moveComicBookCollectionEntry(userId, batman.toString(), full.id.value)

        // Then: refused, and the box it stayed in keeps its name
        assertIs<Result.Failure>(moved)
        assertEquals("New Short Box", store.containers.getValue(from.uuid).name)
    }

    @Test
    fun testTakingAComicOutRenamesTheBox() = runTest {
        // Given
        val box = assertIs<Result.Success<Container>>(service.create(userId, "", ContainerKind.SHORT_BOX)).value
        val (batman, _) = givenComicsIn(box, "Batman", "Suicide Squad")
        service.updateEntrySort(userId, box.id.value, emptyList())
        assertEquals("BATMA-SUISQ", store.containers.getValue(box.uuid).name)

        // When
        val removed = service.removeComicBookCollectionEntryFromContainer(userId, batman.toString())

        // Then
        assertIs<Result.Success<ComicBookCollectionEntry>>(removed)
        assertEquals("SUISQ", store.containers.getValue(box.uuid).name)
    }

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
    fun testTheLibrarysOrderIsTheAccountsOnceChosen() = runTest {
        // Given (FIX-99)
        val titleZToA = ComicBookCollectionSortSpec(listOf(ComicBookCollectionSortLevel(ComicBookCollectionSortField.TITLE, ascending = false)))

        // When
        val before = service.librarySort(userId)
        val saved = service.updateLibrarySort(userId, listOf(EntrySortLevelDto("TITLE", ascending = false)))

        // Then: the default until chosen; then the user's, not anyone else's
        assertEquals(Result.Success(ComicBookCollectionSortSpec()), before)
        assertEquals(Result.Success(titleZToA), saved)
        assertEquals(Result.Success(titleZToA), service.librarySort(userId))
        assertEquals(Result.Success(ComicBookCollectionSortSpec()), service.librarySort(otherUserId))
    }

    @Test
    fun testUpdateLibrarySortWithNoLevelsGoesBackToTheDefault() = runTest {
        // Given
        service.updateLibrarySort(userId, listOf(EntrySortLevelDto("TITLE")))

        // When
        val result = service.updateLibrarySort(userId, emptyList())

        // Then
        assertEquals(Result.Success(ComicBookCollectionSortSpec()), result)
        assertTrue(store.librarySorts.isEmpty())
    }

    @Test
    fun testUpdateLibrarySortRefusesWhatABoxsOrderRefuses() = runTest {
        // When
        val unknown = service.updateLibrarySort(userId, listOf(EntrySortLevelDto("SHOE_SIZE")))
        val tooMany = service.updateLibrarySort(userId, listOf("TITLE", "ISSUE_NUMBER", "WRITER", "ARTIST").map { EntrySortLevelDto(it) })
        val twice = service.updateLibrarySort(userId, listOf(EntrySortLevelDto("TITLE"), EntrySortLevelDto("TITLE", ascending = false)))

        // Then
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Unknown sort field.")), unknown)
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Sort by up to 3 different fields.")), tooMany)
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Sort by up to 3 different fields.")), twice)
        assertTrue(store.librarySorts.isEmpty())
    }

    @Test
    fun testLibrarySortDatabaseFailuresAreUnexpected() = runTest {
        // Given
        store.writeFailure = IllegalStateException("connection reset")
        store.librarySortFailure = IllegalStateException("connection reset")

        // Then
        assertEquals(Result.Failure(ApplicationError.Unexpected("connection reset")), service.librarySort(userId))
        assertEquals(Result.Failure(ApplicationError.Unexpected("connection reset")), service.updateLibrarySort(userId, emptyList()))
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

    private fun Result<Container>.box() = assertIs<Result.Success<Container>>(this).value

    private fun dividerRequest(
        title: String = "",
        color: String = "BLACK",
        position: Int = 0,
    ) = SaveComicBookDividerRequest(title, color, position)

    @Test
    fun testADividerIsAddedChangedMovedAndTakenOut() = runTest {
        // Given (FEAT-47)
        val box = store.givenContainer(userId, "Event Box", ContainerKind.SHORT_BOX)
        store.givenEntriesIn(box, 4)

        // When
        val added = service.addDivider(userId, box.id.value, dividerRequest(" 1.1 Owls ", "PINK", position = 2)).box()
        val id = added.dividers.single().id.value
        val changed = service.updateDivider(userId, box.id.value, id, dividerRequest("1.2 Joker", "GREEN")).box()
        val moved = service.moveDivider(userId, box.id.value, id, 4).box()
        val removed = service.removeDivider(userId, box.id.value, id).box()

        // Then: trimmed, and its place kept when it's changed
        assertEquals(ComicBookDivider(ComicBookDividerId(id), "1.1 Owls", ComicBookDividerColor.PINK, 2), added.dividers.single())
        assertEquals(ComicBookDivider(ComicBookDividerId(id), "1.2 Joker", ComicBookDividerColor.GREEN, 2), changed.dividers.single())
        assertEquals(4, moved.dividers.single().position)
        assertTrue(removed.dividers.isEmpty())
    }

    @Test
    fun testADividerIsCheckedLikeTheApp() = runTest {
        // Given
        val box = store.givenContainer(userId, "Event Box", ContainerKind.SHORT_BOX)
        val invalid = { message: String -> Result.Failure(ApplicationError.InvalidInput(message)) }

        // Then
        assertEquals(invalid("Divider titles are up to 12 characters."), service.addDivider(userId, box.id.value, dividerRequest("1.1 - Court of Owls")))
        assertEquals(invalid("That isn't one of the divider colours."), service.addDivider(userId, box.id.value, dividerRequest(color = "TEAL")))
        assertEquals(invalid("That isn't a place in the box."), service.addDivider(userId, box.id.value, dividerRequest(position = -1)))
        assertEquals(invalid("That isn't a place in the box."), service.moveDivider(userId, box.id.value, UUID.randomUUID().toString(), -1))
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
        assertEquals(invalid("Full is full, so there's no room for a divider."), service.addDivider(userId, full.id.value, dividerRequest()))
        assertEquals(invalid("Dividers go in boxes, not stacks."), service.addDivider(userId, stack.id.value, dividerRequest()))
        assertEquals(Result.Failure(ApplicationError.NotFound), service.addDivider(userId, theirs.id.value, dividerRequest()))
        assertEquals(Result.Failure(ApplicationError.NotFound), service.removeDivider(userId, "not-a-uuid", "nor-this"))
        assertEquals(Result.Failure(ApplicationError.NotFound), service.updateDivider(userId, full.id.value, UUID.randomUUID().toString(), dividerRequest()))
    }

    @Test
    fun testAStoreFailureIsUnexpected() = runTest {
        // Given
        val box = store.givenContainer(userId, "Event Box", ContainerKind.SHORT_BOX)
        store.writeFailure = IllegalStateException("database down")

        // When / Then
        assertEquals(Result.Failure(ApplicationError.Unexpected("database down")), service.addDivider(userId, box.id.value, dividerRequest()))
    }

    @Test
    fun testComicsLeavingABoxFitItsDividers() = runTest {
        // Given: two comics in a box and a divider after them
        val box = store.givenContainer(userId, "Event Box", ContainerKind.SHORT_BOX)
        val stack = store.givenContainer(userId, "To Read", ContainerKind.STACK)
        val (batman, squad) = givenComicsIn(box, "Batman", "Suicide Squad")
        service.addDivider(userId, box.id.value, dividerRequest(position = 2))

        // When: one moves to a stack, the other comes out of its container
        service.moveComicBookCollectionEntry(userId, batman.toString(), stack.id.value)
        service.removeComicBookCollectionEntryFromContainer(userId, squad.toString())

        // Then: the divider is back at the front, the only thing left
        assertEquals(listOf(userId to box.uuid, userId to box.uuid), store.fits)
        assertEquals(0, store.containers.getValue(box.uuid).dividers.single().position)
    }
}
