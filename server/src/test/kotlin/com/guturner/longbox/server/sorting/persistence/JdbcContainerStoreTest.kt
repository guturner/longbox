package com.guturner.longbox.server.sorting.persistence

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.labeling.constants.ContainerLabelLogo
import com.guturner.longbox.domain.labeling.constants.ContainerLabelTextPosition
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSortField
import com.guturner.longbox.domain.sorting.constants.ComicBookDividerColor
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortLevel
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.ComicBookDivider
import com.guturner.longbox.domain.sorting.entities.ComicBookDividerDraft
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.entities.OverflowBox
import com.guturner.longbox.server.Fixtures
import com.guturner.longbox.server.TestDatabase
import com.guturner.longbox.server.collecting.persistence.JdbcCollectionStore
import com.guturner.longbox.server.collecting.ports.EntryMoveResult
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.common.prepare
import com.guturner.longbox.server.common.querySingle
import com.guturner.longbox.server.common.update
import com.guturner.longbox.server.givenCatalogIssue
import com.guturner.longbox.server.givenUser
import com.guturner.longbox.server.sorting.ports.DividerChange
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import java.time.Instant
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [JdbcContainerStore] against a real, migrated Postgres. Skipped when Docker isn't running. */
class JdbcContainerStoreTest {

    private lateinit var db: Database
    private lateinit var store: JdbcContainerStore
    private lateinit var entries: JdbcCollectionStore
    private lateinit var owner: UUID
    private lateinit var stranger: UUID

    private val addedAt = Instant.parse("2026-12-04T12:00:00Z")

    @BeforeTest
    fun setUp() {
        db = TestDatabase.clean()
        store = JdbcContainerStore(db)
        entries = JdbcCollectionStore(db)
        runBlocking {
            owner = db.givenUser("guy@example.com")
            stranger = db.givenUser("stranger@example.com")
            db.givenCatalogIssue(Fixtures.comicBook(id = ISSUE_ID))
        }
    }

    private val Container.uuid: UUID get() = UUID.fromString(id.value)

    private fun EntryMoveResult.movedEntry() = assertIs<EntryMoveResult.Moved>(this).entry

    /** Files [count] new comics in [box] directly, past its limit if asked, as before limits were enforced. */
    private suspend fun givenEntriesIn(
        box: Container,
        count: Int,
    ): List<UUID> = (1..count).map { n ->
        val id = entries.insertPending(owner, "%012d".format(n + box.sortOrder * 10_000L), addedAt.plusSeconds(n.toLong()), clientMutationId = null).first
        db.transaction { prepare("update collection_entry set container_id = ? where id = ?", box.uuid, id).update() }
        id
    }

    private suspend fun givenContainer(
        name: String,
        kind: ContainerKind = ContainerKind.LONG_BOX,
        userId: UUID = owner,
    ) = store.insert(userId, UUID.randomUUID(), name, kind)

    private suspend fun givenPendingEntry(code: String = BARCODE): UUID = entries.insertPending(owner, code, addedAt, clientMutationId = null).first

    private suspend fun givenResolvedEntry(code: String = BARCODE): UUID =
        givenPendingEntry(code).also { entries.markResolved(it, ISSUE_ID, ownedCoverName = null) }

    @Test
    fun testInsertAppendsToTheEndOfTheUsersOrder() = runTest {
        // Given
        givenContainer("Stranger's Box", userId = stranger)

        // When
        val first = givenContainer("Long Box 1")
        val second = givenContainer("To Read", ContainerKind.STACK)

        // Then
        assertEquals(1, first.sortOrder)
        assertEquals(2, second.sortOrder)
        assertEquals(listOf("Long Box 1", "To Read"), store.list(owner).map { it.name })
        assertEquals(ContainerKind.STACK, store.find(owner, second.uuid)?.kind)
    }

    @Test
    fun testFindAnotherUsersContainerReturnsNull() = runTest {
        // Given
        val box = givenContainer("Long Box 1")

        // When
        val found = store.find(stranger, box.uuid)

        // Then
        assertNull(found)
    }

    @Test
    fun testListCountsTheEntriesInEachContainer() = runTest {
        // Given
        val box = givenContainer("Long Box 1")
        val empty = givenContainer("Short Box 1", ContainerKind.SHORT_BOX)
        store.moveEntry(owner, givenResolvedEntry(BARCODE), box.uuid)
        store.moveEntry(owner, givenResolvedEntry(OTHER_BARCODE), box.uuid)

        // When
        val counts = store.list(owner).associate { it.name to it.entryCount }

        // Then
        assertEquals(mapOf(box.name to 2, empty.name to 0), counts)
    }

    @Test
    fun testRenameChangesOnlyTheOwnersContainer() = runTest {
        // Given
        val box = givenContainer("Long Box 1")

        // When
        val byStranger = store.rename(stranger, box.uuid, "Mine now")
        val byOwner = store.rename(owner, box.uuid, "Bronze Age")

        // Then
        assertNull(byStranger)
        assertEquals("Bronze Age", byOwner?.name)
        assertEquals("Bronze Age", store.find(owner, box.uuid)?.name)
    }

    @Test
    fun testUpdateLabelSavesAndClearsTheLabel() = runTest {
        // Given
        val box = givenContainer("Long Box 1")
        val label = ContainerLabel(ContainerLabelLogo.BATMAN, "BAT 1-50", ContainerLabelTextPosition.BELOW, showInQr = false)

        // When
        val labelled = store.updateLabel(owner, box.uuid, label)
        val cleared = store.updateLabel(owner, box.uuid, null)

        // Then
        assertEquals(label, labelled?.label)
        assertNull(cleared?.label)
    }

    @Test
    fun testUpdateLabelOnAnotherUsersContainerReturnsNull() = runTest {
        // Given
        val box = givenContainer("Long Box 1")

        // When
        val result = store.updateLabel(stranger, box.uuid, ContainerLabel(ContainerLabelLogo.DC))

        // Then
        assertNull(result)
        assertNull(store.find(owner, box.uuid)?.label)
    }

    @Test
    fun testReorderSavesTheNewOrder() = runTest {
        // Given
        val a = givenContainer("A")
        val b = givenContainer("B")
        val c = givenContainer("C")

        // When — every container swaps into a slot another one holds, which the unique
        // (user_id, sort_order) index rejects if the rows are written one by one.
        store.reorder(owner, listOf(c.uuid, a.uuid, b.uuid))

        // Then
        assertEquals(listOf("C" to 1, "A" to 2, "B" to 3), store.list(owner).map { it.name to it.sortOrder })
    }

    @Test
    fun testReorderIgnoresAnotherUsersContainers() = runTest {
        // Given
        val mine = givenContainer("Mine")
        val theirs = givenContainer("Theirs", userId = stranger)

        // When
        store.reorder(owner, listOf(theirs.uuid, mine.uuid))

        // Then
        assertEquals(1, store.find(stranger, theirs.uuid)?.sortOrder)
        assertEquals(2, store.find(owner, mine.uuid)?.sortOrder)
    }

    @Test
    fun testInsertFillsTheFirstEmptyShelfSlot() = runTest {
        // Given — a gap at slot 1
        val a = givenContainer("A")
        store.updateLayout(owner, listOf(null, a.uuid))

        // When
        val b = givenContainer("B")

        // Then
        assertEquals(1, b.sortOrder)
        assertEquals(listOf("B" to 1, "A" to 2), store.list(owner).map { it.name to it.sortOrder })
    }

    @Test
    fun testUpdateLayoutSavesSlotsWithGaps() = runTest {
        // Given
        val a = givenContainer("A")
        val b = givenContainer("B")
        val c = givenContainer("C")

        // When — every container lands on a slot another one held
        val result = store.updateLayout(owner, listOf(c.uuid, null, a.uuid, null, null, null, b.uuid))

        // Then
        assertEquals(listOf("C" to 1, "A" to 3, "B" to 7), result.map { it.name to it.sortOrder })
        assertEquals(result, store.list(owner))
    }

    @Test
    fun testUpdateLayoutPlacesContainersItLeavesOut() = runTest {
        // Given — "New" was created on another device after this layout was read
        val a = givenContainer("A")
        val b = givenContainer("B")
        val new = givenContainer("New")

        // When — b is dropped on New's slot
        store.updateLayout(owner, listOf(a.uuid, null, b.uuid))

        // Then
        assertEquals(listOf("A" to 1, "New" to 2, "B" to 3), store.list(owner).map { it.name to it.sortOrder })
        assertEquals(2, store.find(owner, new.uuid)?.sortOrder)
    }

    @Test
    fun testUpdateLayoutIgnoresAnotherUsersContainers() = runTest {
        // Given
        val mine = givenContainer("Mine")
        val theirs = givenContainer("Theirs", userId = stranger)

        // When
        store.updateLayout(owner, listOf(theirs.uuid, mine.uuid))

        // Then
        assertEquals(1, store.find(stranger, theirs.uuid)?.sortOrder)
        assertEquals(2, store.find(owner, mine.uuid)?.sortOrder)
    }

    @Test
    fun testUpdateLayoutOnlyIfUnarranged() = runTest {
        // Given
        val a = givenContainer("A")
        val b = givenContainer("B")

        // When — the first carried-over layout applies, the second finds the shelves arranged
        store.updateLayout(owner, listOf(b.uuid, a.uuid), onlyIfUnarranged = true)
        store.updateLayout(owner, listOf(null, a.uuid, b.uuid), onlyIfUnarranged = true)

        // Then
        assertEquals(listOf("B" to 1, "A" to 2), store.list(owner).map { it.name to it.sortOrder })
    }

    @Test
    fun testEntrySortIsSavedForEveryDevice() = runTest {
        // Given
        val box = givenContainer("Long Box 1")
        val sort = ComicBookCollectionSortSpec(
            listOf(
                ComicBookCollectionSortLevel(ComicBookCollectionSortField.TITLE),
                ComicBookCollectionSortLevel(ComicBookCollectionSortField.ISSUE_NUMBER, ascending = false),
            ),
        )

        // When
        val updated = store.updateEntrySort(owner, box.uuid, sort)

        // Then: returned, and listed for any device that asks
        assertEquals(sort, assertNotNull(updated).entrySort)
        assertEquals(sort, store.list(owner).single().entrySort)
    }

    @Test
    fun testEntrySortCanGoBackToTheDefault() = runTest {
        // Given
        val box = givenContainer("Long Box 1")
        store.updateEntrySort(owner, box.uuid, ComicBookCollectionSortSpec(listOf(ComicBookCollectionSortLevel(ComicBookCollectionSortField.TITLE))))

        // When
        store.updateEntrySort(owner, box.uuid, ComicBookCollectionSortSpec())

        // Then
        assertEquals(ComicBookCollectionSortSpec(), store.list(owner).single().entrySort)
    }

    @Test
    fun testTheLibrarysOrderIsSavedPerAccountAndReplaced() = runTest {
        // Given (FIX-99)
        val byTitle = ComicBookCollectionSortSpec(
            listOf(
                ComicBookCollectionSortLevel(ComicBookCollectionSortField.TITLE),
                ComicBookCollectionSortLevel(ComicBookCollectionSortField.ISSUE_NUMBER, ascending = false),
            ),
        )
        val byIssue = ComicBookCollectionSortSpec(listOf(ComicBookCollectionSortLevel(ComicBookCollectionSortField.ISSUE_NUMBER)))

        // When
        val before = store.librarySort(owner)
        store.saveLibrarySort(owner, byTitle)
        val afterFirst = store.librarySort(owner)
        store.saveLibrarySort(owner, byIssue)

        // Then: the default until chosen; the latest wins; nobody else's changes
        assertEquals(ComicBookCollectionSortSpec(), before)
        assertEquals(byTitle, afterFirst)
        assertEquals(byIssue, store.librarySort(owner))
        assertEquals(ComicBookCollectionSortSpec(), store.librarySort(stranger))
    }

    @Test
    fun testTheLibrarysOrderCanGoBackToTheDefault() = runTest {
        // Given
        store.saveLibrarySort(owner, ComicBookCollectionSortSpec(listOf(ComicBookCollectionSortLevel(ComicBookCollectionSortField.TITLE))))

        // When
        store.saveLibrarySort(owner, ComicBookCollectionSortSpec())

        // Then
        assertEquals(ComicBookCollectionSortSpec(), store.librarySort(owner))
    }

    @Test
    fun testEntrySortOfAnotherUsersContainerIsNotChanged() = runTest {
        // Given
        val theirs = givenContainer("Their Box", userId = stranger)

        // When
        val sort = ComicBookCollectionSortSpec(listOf(ComicBookCollectionSortLevel(ComicBookCollectionSortField.TITLE)))
        val updated = store.updateEntrySort(owner, theirs.uuid, sort)

        // Then
        assertNull(updated)
        assertEquals(ComicBookCollectionSortSpec(), store.list(stranger).single().entrySort)
    }

    @Test
    fun testDeleteUnfilesItsEntries() = runTest {
        // Given
        val box = givenContainer("Long Box 1")
        val entryId = givenResolvedEntry()
        store.moveEntry(owner, entryId, box.uuid)

        // When
        val byStranger = store.delete(stranger, box.uuid)
        val byOwner = store.delete(owner, box.uuid)

        // Then
        assertFalse(byStranger)
        assertTrue(byOwner)
        assertNull(store.find(owner, box.uuid))
        val entry = assertNotNull(entries.find(owner, entryId), "deleting a box keeps the comics")
        assertNull(entry.containerId)
    }

    @Test
    fun testMoveEntryIntoABoxFilesItInTheBox() = runTest {
        // Given
        val box = givenContainer("Long Box 1")
        val entryId = givenResolvedEntry()

        // When
        val moved = store.moveEntry(owner, entryId, box.uuid).movedEntry()

        // Then
        assertEquals(ComicBookCollectionEntryLifecycleState.IN_BOX, moved.state)
        assertEquals(box.id, moved.containerId)
        assertEquals("Long Box 1", moved.containerName)
        assertEquals("Batman (2024) #1", moved.comicBook?.displayTitle)
    }

    @Test
    fun testMoveEntryIntoAStackPutsItInTheStack() = runTest {
        // Given
        val box = givenContainer("Long Box 1")
        val stack = givenContainer("To Read", ContainerKind.STACK)
        val entryId = givenResolvedEntry()
        store.moveEntry(owner, entryId, box.uuid)

        // When
        val moved = store.moveEntry(owner, entryId, stack.uuid).movedEntry()

        // Then
        assertEquals(ComicBookCollectionEntryLifecycleState.IN_STACK, moved.state)
        assertEquals(stack.id, moved.containerId)
    }

    @Test
    fun testMoveEntryStillAwaitingLookupKeepsItQueued() = runTest {
        // Given
        val box = givenContainer("Long Box 1")
        val entryId = givenPendingEntry()

        // When
        val moved = store.moveEntry(owner, entryId, box.uuid).movedEntry()

        // Then
        assertEquals(ComicBookCollectionEntryLifecycleState.PENDING, moved.state)
        assertEquals(box.id, moved.containerId)
        val claimed = entries.claimNextDue(Instant.now().plusSeconds(60), maxNotFoundRetries = 3)
        assertEquals(entryId, claimed?.entryId, "the scan worker still picks it up")
    }

    @Test
    fun testMoveEntryWithFailedLookupKeepsItRetryable() = runTest {
        // Given
        val box = givenContainer("Long Box 1")
        val entryId = givenPendingEntry()
        entries.markNotFound(entryId, retryAt = Instant.now())

        // When
        val moved = store.moveEntry(owner, entryId, box.uuid).movedEntry()

        // Then
        assertEquals(ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED, moved.state)
    }

    @Test
    fun testMoveEntryIntoAnotherUsersContainerIsRefused() = runTest {
        // Given
        val theirs = givenContainer("Theirs", userId = stranger)
        val entryId = givenResolvedEntry()

        // When
        val moved = store.moveEntry(owner, entryId, theirs.uuid)

        // Then
        assertEquals(EntryMoveResult.NotFound, moved)
        assertNull(entries.find(owner, entryId)?.containerId)
    }

    @Test
    fun testMoveAnotherUsersEntryIsRefused() = runTest {
        // Given
        val entryId = givenResolvedEntry()
        val theirBox = givenContainer("Theirs", userId = stranger)

        // When
        val moved = store.moveEntry(stranger, entryId, theirBox.uuid)

        // Then
        assertEquals(EntryMoveResult.NotFound, moved)
        assertNull(entries.find(owner, entryId)?.containerId)
    }

    @Test
    fun testRemoveFromContainerReturnsItToTheStack() = runTest {
        // Given
        val box = givenContainer("Long Box 1")
        val entryId = givenResolvedEntry()
        store.moveEntry(owner, entryId, box.uuid)

        // When
        val removed = store.removeFromContainer(owner, entryId)

        // Then
        assertEquals(ComicBookCollectionEntryLifecycleState.IN_STACK, removed?.state)
        assertNull(removed?.containerId)
        assertNull(removed?.containerName)
    }

    @Test
    fun testRemoveFromContainerStillAwaitingLookupKeepsItQueued() = runTest {
        // Given
        val box = givenContainer("Long Box 1")
        val entryId = givenPendingEntry()
        store.moveEntry(owner, entryId, box.uuid)

        // When
        val removed = store.removeFromContainer(owner, entryId)

        // Then
        assertEquals(ComicBookCollectionEntryLifecycleState.PENDING, removed?.state)
        assertNull(removed?.containerId)
    }

    @Test
    fun testRemoveFromContainerForAnotherUserReturnsNull() = runTest {
        // Given
        val box = givenContainer("Long Box 1")
        val entryId = givenResolvedEntry()
        store.moveEntry(owner, entryId, box.uuid)

        // When
        val removed = store.removeFromContainer(stranger, entryId)

        // Then
        assertNull(removed)
        assertEquals(box.id, entries.find(owner, entryId)?.containerId)
    }

    @Test
    fun testMoveEntryIntoAFullBoxIsRefused() = runTest {
        // Given: 150 of 150
        val box = givenContainer("Short Box 1", ContainerKind.SHORT_BOX)
        givenEntriesIn(box, 150)
        val entryId = givenResolvedEntry()

        // When
        val moved = store.moveEntry(owner, entryId, box.uuid)

        // Then
        assertEquals(EntryMoveResult.ContainerFull("Short Box 1", 150), moved)
        assertNull(entries.find(owner, entryId)?.containerId)
        assertEquals(150, store.find(owner, box.uuid)?.entryCount)
    }

    @Test
    fun testMoveEntryIntoTheLastSlotFillsTheBox() = runTest {
        // Given: 149 of 150
        val box = givenContainer("Short Box 1", ContainerKind.SHORT_BOX)
        givenEntriesIn(box, 149)

        // When
        val moved = store.moveEntry(owner, givenResolvedEntry(), box.uuid).movedEntry()

        // Then
        assertEquals(box.id, moved.containerId)
        assertEquals(150, store.find(owner, box.uuid)?.entryCount)
    }

    @Test
    fun testMoveEntryAlreadyInAFullBoxDoesntCountAgainstItself() = runTest {
        // Given
        val box = givenContainer("Short Box 1", ContainerKind.SHORT_BOX)
        val inBox = givenEntriesIn(box, 150)

        // When
        val moved = store.moveEntry(owner, inBox.first(), box.uuid)

        // Then
        assertIs<EntryMoveResult.Moved>(moved)
    }

    @Test
    fun testMoveEntryIntoAStackHasNoLimit() = runTest {
        // Given
        val stack = givenContainer("To Read", ContainerKind.STACK)
        givenEntriesIn(stack, 310)

        // When
        val moved = store.moveEntry(owner, givenResolvedEntry(), stack.uuid)

        // Then
        assertEquals(stack.id, moved.movedEntry().containerId)
    }

    @Test
    fun testMoveEntryToOverflowMakesAnOverflowLongBox() = runTest {
        // Given
        givenContainer("Short Box 1", ContainerKind.SHORT_BOX)
        val entryId = givenPendingEntry()

        // When
        val moved = store.moveEntryToOverflow(owner, entryId)

        // Then: a new long box in the first free slot, and the scan still awaits its lookup
        val overflow = store.list(owner).single { it.name == OverflowBox.NAME }
        assertEquals(ContainerKind.LONG_BOX, overflow.kind)
        assertEquals(2, overflow.sortOrder)
        assertEquals(overflow.id, moved?.containerId)
        assertEquals(ComicBookCollectionEntryLifecycleState.PENDING, moved?.state)
    }

    @Test
    fun testMoveEntryToOverflowReusesOneWithRoom() = runTest {
        // Given
        store.moveEntryToOverflow(owner, givenResolvedEntry(BARCODE))

        // When
        store.moveEntryToOverflow(owner, givenResolvedEntry(OTHER_BARCODE))

        // Then
        val overflow = store.list(owner).single { it.name == OverflowBox.NAME }
        assertEquals(2, overflow.entryCount)
    }

    @Test
    fun testMoveEntryToOverflowStartsAnotherWhenItsFull() = runTest {
        // Given: "Overflow" is full
        val first = givenContainer(OverflowBox.NAME)
        givenEntriesIn(first, 300)

        // When
        val moved = store.moveEntryToOverflow(owner, givenResolvedEntry())

        // Then
        assertEquals("${OverflowBox.NAME} 2", moved?.containerName)
        assertEquals(300, store.find(owner, first.uuid)?.entryCount)
    }

    @Test
    fun testMoveEntryToOverflowIgnoresOtherBoxesAndShortBoxes() = runTest {
        // Given: a short box called Overflow, and a long box with room under another name
        givenContainer(OverflowBox.NAME, ContainerKind.SHORT_BOX)
        givenContainer("Overflowing With Batman")

        // When
        val moved = store.moveEntryToOverflow(owner, givenResolvedEntry())

        // Then: a long box named Overflow is made for it
        val overflow = store.list(owner).single { it.name == OverflowBox.NAME && it.kind == ContainerKind.LONG_BOX }
        assertEquals(overflow.id, moved?.containerId)
    }

    @Test
    fun testMoveAnotherUsersEntryToOverflowIsRefused() = runTest {
        // Given
        val entryId = givenResolvedEntry()

        // When
        val moved = store.moveEntryToOverflow(stranger, entryId)

        // Then: no box is made for the stranger
        assertNull(moved)
        assertTrue(store.list(stranger).isEmpty())
        assertNull(entries.find(owner, entryId)?.containerId)
    }

    private companion object {
        const val ISSUE_ID = 140_000L
        const val BARCODE = "761941385480"
        const val OTHER_BARCODE = "75960609558200111"
    }

    @Test
    fun testAutoNamedContainersMayShareANameButTypedOnesMayNot() = runTest {
        // Given: two unnamed boxes (FEAT-37)
        val first = store.insert(owner, UUID.randomUUID(), "BATMA", ContainerKind.SHORT_BOX, autoNamed = true)
        val second = store.insert(owner, UUID.randomUUID(), "BATMA", ContainerKind.SHORT_BOX, autoNamed = true)

        // Then: both kept, flagged as auto-named
        assertTrue(store.list(owner).filter { it.name == "BATMA" }.all { it.isAutoNamed })
        assertEquals(setOf(first.id, second.id), store.list(owner).map { it.id }.toSet())

        // And: typed names are still one per kind, even next to an auto name
        givenContainer("Keepers", ContainerKind.SHORT_BOX)
        val typedAgain = runCatching { givenContainer("Keepers", ContainerKind.SHORT_BOX) }
        assertTrue(typedAgain.isFailure)
        assertFalse(givenContainer("BATMA", ContainerKind.SHORT_BOX).isAutoNamed)
    }

    @Test
    fun testRenameSetsWhetherTheNameIsAutomatic() = runTest {
        // Given
        val box = givenContainer("Keepers", ContainerKind.SHORT_BOX)

        // When: cleared, so named from its titles
        val auto = assertNotNull(store.rename(owner, box.uuid, "BATMA-SUISQ", autoNamed = true))

        // Then
        assertTrue(auto.isAutoNamed)
        assertTrue(assertNotNull(store.find(owner, box.uuid)).isAutoNamed)

        // When: typed again
        val typed = assertNotNull(store.rename(owner, box.uuid, "Keepers"))

        // Then
        assertFalse(typed.isAutoNamed)
        assertEquals("Keepers", typed.name)
    }

    @Test
    fun testContainerOfFindsTheOwnerAndContainerOfAFiledComic() = runTest {
        // Given: one comic in a box, one not in any (FEAT-37)
        val box = givenContainer("Keepers", ContainerKind.SHORT_BOX)
        val (filed) = givenEntriesIn(box, 1)
        val loose = entries.insertPending(owner, "000000000001", addedAt, clientMutationId = null).first

        // Then
        assertEquals(owner to box.uuid, store.containerOf(filed))
        assertNull(store.containerOf(loose))
        assertNull(store.containerOf(UUID.randomUUID()))
    }

    private fun DividerChange.box() = assertIs<DividerChange.Changed>(this).container

    private fun Container.dividerPositions() = dividers.associate { it.title to it.position }

    private suspend fun givenDivider(
        box: Container,
        title: String,
        position: Int,
        color: ComicBookDividerColor = ComicBookDividerColor.BLACK,
    ): ComicBookDivider {
        val id = UUID.randomUUID()
        val added = store.insertDivider(owner, box.uuid, id, ComicBookDividerDraft(title, color), position).box()
        return added.dividers.single { it.id.value == id.toString() }
    }

    @Test
    fun testDividersAreSavedWithTheirBoxForEveryDevice() = runTest {
        // Given (FEAT-47)
        val box = givenContainer("Event Box", ContainerKind.SHORT_BOX)
        givenEntriesIn(box, 4)

        // When
        val divider = givenDivider(box, "1.1 Owls", 2, ComicBookDividerColor.PINK)

        // Then: listed and found with the box, and nobody else's
        assertEquals(listOf(divider), store.find(owner, box.uuid)?.dividers)
        assertEquals(listOf(divider), store.list(owner).single().dividers)
        assertEquals(ComicBookDivider(divider.id, "1.1 Owls", ComicBookDividerColor.PINK, 2), divider)
        assertEquals(DividerChange.NotFound, store.insertDivider(stranger, box.uuid, UUID.randomUUID(), ComicBookDividerDraft(), 0))
    }

    @Test
    fun testANewDividerPushesOneInItsPlaceBack() = runTest {
        // Given
        val box = givenContainer("Event Box", ContainerKind.SHORT_BOX)
        givenEntriesIn(box, 4)
        givenDivider(box, "A", 2)

        // When
        givenDivider(box, "B", 2)

        // Then
        assertEquals(mapOf("B" to 2, "A" to 3), store.find(owner, box.uuid)?.dividerPositions())
    }

    @Test
    fun testEachDividerTakesTheRoomOfAComic() = runTest {
        // Given: 149 comics and a divider fill a short box
        val box = givenContainer("Event Box", ContainerKind.SHORT_BOX)
        givenEntriesIn(box, 149)
        givenDivider(box, "A", 0)

        // When
        val divider = store.insertDivider(owner, box.uuid, UUID.randomUUID(), ComicBookDividerDraft(), 0)
        val comic = store.moveEntry(owner, givenResolvedEntry(), box.uuid)

        // Then
        assertEquals(DividerChange.Full("Event Box", 149), divider)
        assertEquals(EntryMoveResult.ContainerFull("Event Box", 149), comic)
        assertEquals(149, store.find(owner, box.uuid)?.capacity)
    }

    @Test
    fun testStacksHaveNoDividers() = runTest {
        // Given
        val stack = givenContainer("To Read", ContainerKind.STACK)

        // When / Then
        assertEquals(DividerChange.NotABox, store.insertDivider(owner, stack.uuid, UUID.randomUUID(), ComicBookDividerDraft(), 0))
    }

    @Test
    fun testADividerIsChangedMovedAndTakenOut() = runTest {
        // Given
        val box = givenContainer("Event Box", ContainerKind.SHORT_BOX)
        givenEntriesIn(box, 4)
        val a = givenDivider(box, "A", 0)
        givenDivider(box, "B", 3)
        val aId = UUID.fromString(a.id.value)

        // When
        val changed = store.updateDivider(owner, box.uuid, aId, ComicBookDividerDraft("A2", ComicBookDividerColor.GREEN)).box()
        val moved = store.moveDivider(owner, box.uuid, aId, 3).box()
        val removed = store.deleteDivider(owner, box.uuid, aId).box()

        // Then: dropped where B stands, it takes the place and B makes way
        assertEquals(ComicBookDividerColor.GREEN, changed.dividers.single { it.title == "A2" }.color)
        assertEquals(mapOf("A2" to 3, "B" to 4), moved.dividerPositions())
        assertEquals(mapOf("B" to 4), removed.dividerPositions())
        assertEquals(DividerChange.NotFound, store.deleteDivider(owner, box.uuid, aId))
        assertEquals(DividerChange.NotFound, store.moveDivider(stranger, box.uuid, aId, 0))
    }

    @Test
    fun testDividersLeftPastTheEndMoveToTheEndAndStay() = runTest {
        // Given: a divider at 40 in a box of 40 comics
        val box = givenContainer("Event Box", ContainerKind.SHORT_BOX)
        val comics = givenEntriesIn(box, 40)
        givenDivider(box, "A", 40)

        // When: 10 comics leave, then the box is told
        comics.take(10).forEach { store.removeFromContainer(owner, it) }
        store.fitDividers(owner, box.uuid)
        givenEntriesIn(box.copy(sortOrder = box.sortOrder + 1), 10)

        // Then: it moved to the end, 30, and stays there as the box fills again
        assertEquals(mapOf("A" to 30), store.find(owner, box.uuid)?.dividerPositions())
    }

    @Test
    fun testDeletingABoxTakesItsDividers() = runTest {
        // Given
        val box = givenContainer("Event Box", ContainerKind.SHORT_BOX)
        givenDivider(box, "A", 0)

        // When
        store.delete(owner, box.uuid)

        // Then
        assertEquals(0, db.transaction { prepare("select count(*) from container_divider").querySingle { it.getInt(1) } })
    }
}
