package com.guturner.longbox.domain.sorting.usecases

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.sorting.constants.ComicBookDividerColor
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookDivider
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.results.ContainerRoom
import com.guturner.longbox.testing.FakeComicBookCollectionRepository
import com.guturner.longbox.testing.FakeContainerRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** FIX-72: a full box refuses more comics, scanned or moved. */
class CheckContainerRoomUseCaseTest {

    private val boxId = ContainerId("box")
    private val otherBoxId = ContainerId("other")

    private val collection = FakeComicBookCollectionRepository()
    private val containers = FakeContainerRepository()
    private val checkRoom = CheckContainerRoomUseCase(collection, containers)

    private fun container(
        kind: ContainerKind,
        entryCount: Int = 0,
        id: ContainerId = boxId,
    ) = Container(id, "Short Box 1", kind, entryCount, createdAtEpochMillis = 0)

    private fun entry(
        id: String,
        containerId: ContainerId? = null,
    ) = ComicBookCollectionEntry(
        id = ComicBookCollectionEntryId(id),
        scannedBarcode = "000000000000",
        state = ComicBookCollectionEntryLifecycleState.IN_BOX,
        comicBook = null,
        ownedCoverName = null,
        addedAtEpochMillis = 0,
        containerId = containerId,
    )

    /** [count] comics in [containerId], with ids "<prefix>0".."<prefix>n". */
    private fun entriesIn(
        containerId: ContainerId,
        count: Int,
        prefix: String = "in",
    ) = (0 until count).map { entry("$prefix$it", containerId) }

    @Test
    fun testStackAlwaysFits() = runTest {
        // Given
        containers.containers.value = listOf(container(ContainerKind.STACK, entryCount = 10_000))

        // When
        val room = checkRoom(boxId, newComics = 50)

        // Then
        assertEquals(ContainerRoom.Fits, room)
    }

    @Test
    fun testUnknownContainerFits() = runTest {
        // When
        val room = checkRoom(boxId, newComics = 1)

        // Then: the server says whether it exists
        assertEquals(ContainerRoom.Fits, room)
    }

    @Test
    fun testScanFitsUpToTheLastSlot() = runTest {
        // Given: 149 of 150
        containers.containers.value = listOf(container(ContainerKind.SHORT_BOX))
        collection.entries.value = entriesIn(boxId, 149)

        // When
        val room = checkRoom(boxId, newComics = 1)

        // Then
        assertEquals(ContainerRoom.Fits, room)
    }

    @Test
    fun testScanIntoAFullBoxIsRefused() = runTest {
        // Given: 150 of 150
        containers.containers.value = listOf(container(ContainerKind.SHORT_BOX))
        collection.entries.value = entriesIn(boxId, 150) + entriesIn(otherBoxId, 20, prefix = "elsewhere")

        // When
        val room = checkRoom(boxId, newComics = 1)

        // Then
        val full = assertIs<ContainerRoom.Full>(room)
        assertEquals(0, full.room)
        assertEquals(1, full.incoming)
        assertEquals(150, full.container.entryCount)
    }

    @Test
    fun testQueuedScansCountTowardsTheBox() = runTest {
        // Given: the cached count is stale, but 300 comics sit in the long box on this device
        containers.containers.value = listOf(container(ContainerKind.LONG_BOX, entryCount = 10))
        collection.entries.value = entriesIn(boxId, 300)

        // When
        val room = checkRoom(boxId, newComics = 1)

        // Then
        assertIs<ContainerRoom.Full>(room)
    }

    @Test
    fun testCachedCountCountsWhenTheLibraryHasntLoaded() = runTest {
        // Given
        containers.containers.value = listOf(container(ContainerKind.LONG_BOX, entryCount = 300))

        // When
        val room = checkRoom(boxId, newComics = 1)

        // Then
        assertEquals(300, assertIs<ContainerRoom.Full>(room).container.entryCount)
    }

    @Test
    fun testMoveThatWouldOverfillIsRefused() = runTest {
        // Given: 145 of 150, and 6 to move in
        containers.containers.value = listOf(container(ContainerKind.SHORT_BOX))
        val moving = entriesIn(otherBoxId, 6, prefix = "moving")
        collection.entries.value = entriesIn(boxId, 145) + moving

        // When
        val room = checkRoom(boxId, movingEntryIds = moving.map { it.id })

        // Then
        val full = assertIs<ContainerRoom.Full>(room)
        assertEquals(5, full.room)
        assertEquals(6, full.incoming)
    }

    @Test
    fun testMoveThatFillsTheBoxExactlyFits() = runTest {
        // Given: 145 of 150, and 5 to move in
        containers.containers.value = listOf(container(ContainerKind.SHORT_BOX))
        val moving = entriesIn(otherBoxId, 5, prefix = "moving")
        collection.entries.value = entriesIn(boxId, 145) + moving

        // When
        val room = checkRoom(boxId, movingEntryIds = moving.map { it.id })

        // Then
        assertEquals(ContainerRoom.Fits, room)
    }

    @Test
    fun testComicsAlreadyInTheBoxDontCountAsIncoming() = runTest {
        // Given: a full box, and a selection that's mostly already in it
        containers.containers.value = listOf(container(ContainerKind.SHORT_BOX))
        val inBox = entriesIn(boxId, 150)
        collection.entries.value = inBox + entry("outside")

        // When
        val alreadyThere = checkRoom(boxId, movingEntryIds = inBox.take(3).map { it.id })
        val withOneMore = checkRoom(boxId, movingEntryIds = inBox.take(3).map { it.id } + ComicBookCollectionEntryId("outside"))

        // Then
        assertEquals(ContainerRoom.Fits, alreadyThere)
        assertEquals(1, assertIs<ContainerRoom.Full>(withOneMore).incoming)
    }

    @Test
    fun testTheSameComicTwiceCountsOnce() = runTest {
        // Given: room for one
        containers.containers.value = listOf(container(ContainerKind.SHORT_BOX))
        collection.entries.value = entriesIn(boxId, 149) + entry("outside")
        val outside = ComicBookCollectionEntryId("outside")

        // When
        val room = checkRoom(boxId, movingEntryIds = listOf(outside, outside))

        // Then
        assertEquals(ContainerRoom.Fits, room)
    }

    @Test
    fun testOverfilledBoxReportsNoRoom() = runTest {
        // Given: filled past its limit before limits were enforced
        containers.containers.value = listOf(container(ContainerKind.SHORT_BOX, entryCount = 160))

        // When
        val room = checkRoom(boxId, newComics = 1)

        // Then
        assertEquals(0, assertIs<ContainerRoom.Full>(room).room)
    }

    @Test
    fun testDividersTakeRoomInTheBox() = runTest {
        // Given: 147 comics and two dividers in a 150-comic box (FEAT-47)
        val dividers = listOf(0, 1).map { ComicBookDivider(ComicBookDividerId("d$it"), "", ComicBookDividerColor.BLACK, it) }
        containers.containers.value = listOf(container(ContainerKind.SHORT_BOX).copy(dividers = dividers))
        collection.entries.value = entriesIn(boxId, 147)

        // When
        val one = checkRoom(boxId, newComics = 1)
        val two = checkRoom(boxId, newComics = 2)

        // Then
        assertEquals(ContainerRoom.Fits, one)
        assertEquals(1, assertIs<ContainerRoom.Full>(two).room)
    }
}
