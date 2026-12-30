package com.guturner.longbox.contract.collecting.mappers

import com.guturner.longbox.contract.collecting.dtos.ComicBookAliasDto
import com.guturner.longbox.contract.collecting.dtos.ComicBookCollectionEntryDto
import com.guturner.longbox.contract.collecting.dtos.ComicBookCoverDto
import com.guturner.longbox.contract.collecting.dtos.ComicBookDto
import com.guturner.longbox.contract.collecting.dtos.ComicBookSeriesDto
import com.guturner.longbox.contract.crediting.dtos.ComicBookPublisherDto
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookAlias
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.collecting.entities.ComicBookIssueNumber
import com.guturner.longbox.domain.collecting.entities.ComicBookSeries
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.crediting.constants.ComicBookCreatorRole
import com.guturner.longbox.domain.crediting.entities.ComicBookCreatorCredit
import com.guturner.longbox.domain.crediting.entities.ComicBookCreatorRef
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.tagging.constants.UserStoryArcColor
import com.guturner.longbox.domain.tagging.entities.UserStoryArcRef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ComicBookCollectionEntryMapperTest {

    private val comicBook = ComicBook(
        id = ComicBookId(1),
        publisher = ComicBookPublisher(PublisherId(2), "DC Comics"),
        series = ComicBookSeries(ComicBookSeriesId(3), "Absolute Batman", "Absolute Batman", 1, 2024),
        issueNumber = ComicBookIssueNumber("1"),
        title = "The Zoo, Part One",
        coverDate = CalendarDate(2024, 12, 1),
        storeDate = CalendarDate(2024, 10, 9),
        summary = "A new Batman for a new world.",
        coverA = ComicBookCover("Cover A", "https://static.metron.cloud/a.jpg", "76194138525000111"),
        variantCovers = listOf(ComicBookCover("Cover B Jim Lee Variant", null, "76194138525000121")),
        credits = listOf(
            ComicBookCreatorCredit(ComicBookCreatorRef(ComicBookCreatorId(4), "Scott Snyder"), setOf(ComicBookCreatorRole.WRITER)),
            ComicBookCreatorCredit(
                ComicBookCreatorRef(ComicBookCreatorId(5), "Nick Dragotta"),
                setOf(ComicBookCreatorRole.ARTIST, ComicBookCreatorRole.COVER_ARTIST),
            ),
        ),
        storyArcs = listOf(StoryArcRef(StoryArcId(6), "The Zoo")),
        upc = "76194138525000111",
    )

    private val comicBookDto = ComicBookDto(
        id = 1,
        publisher = ComicBookPublisherDto(2, "DC Comics"),
        series = ComicBookSeriesDto(3, "Absolute Batman", "Absolute Batman", 1, 2024),
        issueNumber = "1",
        coverA = ComicBookCoverDto("Cover A", null, null),
    )

    @Test
    fun testAsComicBookCollectionEntryDto() {
        // Given
        val entry = ComicBookCollectionEntry(
            id = ComicBookCollectionEntryId("100"),
            scannedBarcode = "76194138525000121",
            state = ComicBookCollectionEntryLifecycleState.IN_BOX,
            comicBook = comicBook,
            ownedCoverName = "Cover B Jim Lee Variant",
            addedAtEpochMillis = 1L,
            copyCount = 2,
            containerId = ContainerId("200"),
            containerName = "Shortbox 1",
        )

        // When
        val entryDto = ComicBookCollectionEntryMapper.asComicBookCollectionEntryDto(entry)

        // Then
        assertEquals("100", entryDto.id)
        assertEquals("76194138525000121", entryDto.scannedBarcode)
        assertEquals("IN_BOX", entryDto.state)
        assertEquals(1L, entryDto.comicBook?.id)
        assertEquals("1", entryDto.comicBook?.issueNumber)
        assertEquals("Cover B Jim Lee Variant", entryDto.ownedCoverName)
        assertEquals(1L, entryDto.addedAtEpochMillis)
        assertEquals(2, entryDto.copyCount)
        assertEquals("200", entryDto.containerId)
        assertEquals("Shortbox 1", entryDto.containerName)
    }

    @Test
    fun testAsComicBookCollectionEntryDtoWithUnresolvedEntry() {
        // Given: a fresh scan, not yet looked up in the catalog or sorted into a container
        val entry = ComicBookCollectionEntry(
            id = ComicBookCollectionEntryId("100"),
            scannedBarcode = "76194138525000111",
            state = ComicBookCollectionEntryLifecycleState.PENDING,
            comicBook = null,
            ownedCoverName = null,
            addedAtEpochMillis = 1L,
        )

        // When
        val entryDto = ComicBookCollectionEntryMapper.asComicBookCollectionEntryDto(entry)

        // Then
        assertEquals("PENDING", entryDto.state)
        assertNull(entryDto.comicBook)
        assertNull(entryDto.ownedCoverName)
        assertEquals(1, entryDto.copyCount)
        assertNull(entryDto.containerId)
        assertNull(entryDto.containerName)
    }

    @Test
    fun testAsComicBookCollectionEntry() {
        // Given
        val entryDto = ComicBookCollectionEntryDto(
            id = "100",
            scannedBarcode = "76194138525000121",
            state = "IN_BOX",
            comicBook = comicBookDto,
            ownedCoverName = "Cover B Jim Lee Variant",
            addedAtEpochMillis = 1L,
            copyCount = 2,
            containerId = "200",
            containerName = "Shortbox 1",
        )

        // When
        val entry = ComicBookCollectionEntryMapper.asComicBookCollectionEntry(entryDto)

        // Then
        assertNotNull(entry)
        assertEquals(ComicBookCollectionEntryId("100"), entry.id)
        assertEquals("76194138525000121", entry.scannedBarcode)
        assertEquals(ComicBookCollectionEntryLifecycleState.IN_BOX, entry.state)
        assertEquals(ComicBookId(1), entry.comicBook?.id)
        assertEquals("Cover B Jim Lee Variant", entry.ownedCoverName)
        assertEquals(1L, entry.addedAtEpochMillis)
        assertEquals(2, entry.copyCount)
        assertEquals(ContainerId("200"), entry.containerId)
        assertEquals("Shortbox 1", entry.containerName)
        assertFalse(entry.isQueuedOnDevice)
    }

    @Test
    fun testAsComicBookCollectionEntryWithUnresolvedEntry() {
        // Given: only the required fields, as the server sends a scan still waiting on the catalog
        val entryDto = ComicBookCollectionEntryDto(
            id = "100",
            scannedBarcode = "76194138525000111",
            state = "PENDING",
            addedAtEpochMillis = 1L,
        )

        // When
        val entry = ComicBookCollectionEntryMapper.asComicBookCollectionEntry(entryDto)

        // Then
        assertNotNull(entry)
        assertEquals(ComicBookCollectionEntryLifecycleState.PENDING, entry.state)
        assertNull(entry.comicBook)
        assertNull(entry.ownedCoverName)
        assertEquals(1, entry.copyCount)
        assertNull(entry.containerId)
        assertNull(entry.containerName)
        assertFalse(entry.isLinkedByHand, "older servers don't send linkedByHand")
    }

    @Test
    fun testAsComicBookCollectionEntryMapsEveryLifecycleState() {
        // Given: the parser is a hand-written `when`, so a new lifecycle state must be added there too
        for (state in ComicBookCollectionEntryLifecycleState.entries) {
            val entryDto = ComicBookCollectionEntryDto(id = "100", scannedBarcode = "76194138525000111", state = state.name, addedAtEpochMillis = 1L)

            // When
            val entry = ComicBookCollectionEntryMapper.asComicBookCollectionEntry(entryDto)

            // Then
            assertEquals(state, entry?.state, "\"${state.name}\" must parse back to $state")
        }
    }

    @Test
    fun testAsComicBookCollectionEntryReturnsNullForUnknownState() {
        // Given: a state from a newer server this client doesn't know
        val entryDto = ComicBookCollectionEntryDto(id = "100", scannedBarcode = "76194138525000111", state = "ARCHIVED", addedAtEpochMillis = 1L)

        // When
        val entry = ComicBookCollectionEntryMapper.asComicBookCollectionEntry(entryDto)

        // Then: dropped, not guessed at
        assertNull(entry)
    }

    @Test
    fun testRoundTripPreservesEntry() {
        // Given
        val entry = ComicBookCollectionEntry(
            id = ComicBookCollectionEntryId("100"),
            scannedBarcode = "76194138525000121",
            state = ComicBookCollectionEntryLifecycleState.IN_STACK,
            comicBook = comicBook,
            ownedCoverName = "Cover B Jim Lee Variant",
            addedAtEpochMillis = 1L,
            copyCount = 2,
            containerId = ContainerId("200"),
            containerName = "Stack 1",
            isLinkedByHand = true,
            userStoryArcs = listOf(
                UserStoryArcRef(UserStoryArcId("a1"), "Knightfall", UserStoryArcColor.RED, StoryArcId(42)),
                UserStoryArcRef(UserStoryArcId("a2"), "Reading order"),
            ),
        )

        // When: server → wire → client
        val roundTripped = ComicBookCollectionEntryMapper.asComicBookCollectionEntry(
            ComicBookCollectionEntryMapper.asComicBookCollectionEntryDto(entry),
        )

        // Then: nothing is lost on the wire, including the nested comic's dates, credits and story arcs, and the user's own arcs
        assertEquals(entry, roundTripped)
    }

    @Test
    fun testIsQueuedOnDeviceIsNotSentOverTheWire() {
        // Given: a scan still waiting in the device outbox
        val entry = ComicBookCollectionEntry(
            id = ComicBookCollectionEntryId("local-1"),
            scannedBarcode = "76194138525000111",
            state = ComicBookCollectionEntryLifecycleState.PENDING,
            comicBook = null,
            ownedCoverName = null,
            addedAtEpochMillis = 1L,
            isQueuedOnDevice = true,
        )

        // When
        val roundTripped = ComicBookCollectionEntryMapper.asComicBookCollectionEntry(
            ComicBookCollectionEntryMapper.asComicBookCollectionEntryDto(entry),
        )

        // Then: the outbox flag is device-local, so anything that came over the wire isn't queued
        assertNotNull(roundTripped)
        assertFalse(roundTripped.isQueuedOnDevice)
    }

    @Test
    fun testTheAliasTravelsBothWays() {
        // Given: an issue the user files as Batman #0.5 (FEAT-48)
        val entry = ComicBookCollectionEntry(
            id = ComicBookCollectionEntryId("100"),
            scannedBarcode = "76194138525000111",
            state = ComicBookCollectionEntryLifecycleState.IN_STACK,
            comicBook = comicBook,
            ownedCoverName = null,
            addedAtEpochMillis = 1L,
            alias = ComicBookAlias("Batman", "0.5"),
        )

        // When
        val dto = ComicBookCollectionEntryMapper.asComicBookCollectionEntryDto(entry)
        val back = ComicBookCollectionEntryMapper.asComicBookCollectionEntry(dto)

        // Then
        assertEquals(ComicBookAliasDto("Batman", "0.5"), dto.alias)
        assertEquals(ComicBookAlias("Batman", "0.5"), back?.alias)
    }

    @Test
    fun testNoAliasIsLeftOutOfTheDto() {
        // Given
        val entry = ComicBookCollectionEntry(
            id = ComicBookCollectionEntryId("100"),
            scannedBarcode = "76194138525000111",
            state = ComicBookCollectionEntryLifecycleState.IN_STACK,
            comicBook = comicBook,
            ownedCoverName = null,
            addedAtEpochMillis = 1L,
        )

        // When
        val dto = ComicBookCollectionEntryMapper.asComicBookCollectionEntryDto(entry)

        // Then: and an entry from a server older than FEAT-48 reads as having none
        assertNull(dto.alias)
        assertEquals(ComicBookAlias.NONE, ComicBookCollectionEntryMapper.asComicBookCollectionEntry(dto)?.alias)
    }

    @Test
    fun testACopyWithoutABarcodeIsEmptyTextOnTheWire() {
        // Given: added by title (FEAT-55)
        val entry = ComicBookCollectionEntry(
            id = ComicBookCollectionEntryId("100"),
            scannedBarcode = null,
            state = ComicBookCollectionEntryLifecycleState.IN_STACK,
            comicBook = comicBook,
            ownedCoverName = null,
            addedAtEpochMillis = 1L,
        )

        // When
        val dto = ComicBookCollectionEntryMapper.asComicBookCollectionEntryDto(entry)

        // Then: apps from before FEAT-55 can't read a null here, and this one gets it back as none
        assertEquals("", dto.scannedBarcode)
        assertNull(ComicBookCollectionEntryMapper.asComicBookCollectionEntry(dto)?.scannedBarcode)
    }
}
