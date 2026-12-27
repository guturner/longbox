package com.guturner.longbox.server.collecting.persistence

import com.guturner.longbox.contract.collecting.dtos.CharacterRefDto
import com.guturner.longbox.contract.collecting.mappers.CatalogSearchMapper
import com.guturner.longbox.contract.collecting.mappers.ComicBookMapper
import com.guturner.longbox.contract.crediting.mappers.ComicBookCreatorMapper
import com.guturner.longbox.contract.sorting.dtos.StoryArcRefDto
import com.guturner.longbox.contract.sorting.mappers.StoryArcMapper
import com.guturner.longbox.domain.collecting.entities.CharacterRef
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.CharacterId
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.crediting.constants.ComicBookCreatorRole
import com.guturner.longbox.domain.crediting.entities.ComicBookCreator
import com.guturner.longbox.domain.crediting.entities.ComicBookCreatorCredit
import com.guturner.longbox.domain.crediting.entities.ComicBookCreatorRef
import com.guturner.longbox.server.Fixtures
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

/** The database's own payload format, which has to keep reading the rows saved in the API's format before it existed. */
class CatalogRecordsTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val metronArc = StoryArcRef(StoryArcId(7, IntegrationId.METRON), "Court of Owls")
    private val comicVineArc = StoryArcRef(StoryArcId(55, IntegrationId.COMICVINE), "Night of the Owls")
    private val batman = CharacterRef(CharacterId.of(12, IntegrationId.COMICVINE.value), "Batman")

    private val comicBook = Fixtures.comicBook(1, variantCovers = listOf(ComicBookCover("Cover B", "https://x/b.jpg", "76194134182900121"))).copy(
        title = "Knightfall",
        coverDate = CalendarDate(2024, 1, 1),
        storeDate = CalendarDate(2023, 12, 20),
        summary = "Bane breaks the Bat.",
        credits = listOf(ComicBookCreatorCredit(ComicBookCreatorRef(ComicBookCreatorId(3), "Scott Snyder"), setOf(ComicBookCreatorRole.WRITER))),
        storyArcs = listOf(metronArc, comicVineArc),
        upc = "76194134182900111",
        characters = listOf(batman),
    )

    @Test
    fun testComicBooksRoundTrip() {
        // Then
        assertEquals(comicBook, CatalogRecords.decodeComicBook(CatalogRecords.encodeComicBook(comicBook)))
    }

    @Test
    fun testComicBooksSavedInTheApiFormatStillLoad() {
        // Given
        val saved = json.encodeToString(com.guturner.longbox.contract.collecting.dtos.ComicBookDto.serializer(), ComicBookMapper.asComicBookDto(comicBook))

        // Then
        assertEquals(comicBook, CatalogRecords.decodeComicBook(saved))
    }

    @Test
    fun testArcsAndCreatorsSavedInTheApiFormatStillLoad() {
        // Given
        val arc = StoryArc(StoryArcId(55, IntegrationId.COMICVINE), "Night of the Owls", "Owls everywhere.", "https://x/owl.jpg")
        val creator = ComicBookCreator(ComicBookCreatorId(3), "Scott Snyder", "Writer.", null, CalendarDate(1976, 1, 1), null)
        val savedArc = json.encodeToString(com.guturner.longbox.contract.sorting.dtos.StoryArcDto.serializer(), StoryArcMapper.asStoryArcDto(arc))
        val savedCreator = json.encodeToString(
            com.guturner.longbox.contract.crediting.dtos.ComicBookCreatorDto.serializer(),
            ComicBookCreatorMapper.asComicBookCreatorDto(creator),
        )

        // Then
        assertEquals(arc, CatalogRecords.decodeStoryArc(savedArc))
        assertEquals(arc, CatalogRecords.decodeStoryArc(CatalogRecords.encodeStoryArc(arc)))
        assertEquals(creator, CatalogRecords.decodeComicBookCreator(savedCreator))
        assertEquals(creator, CatalogRecords.decodeComicBookCreator(CatalogRecords.encodeComicBookCreator(creator)))
    }

    @Test
    fun testIssueDetailListsSavedInTheApiFormatStillLoad() {
        // Given
        val arcs = listOf(metronArc, comicVineArc)
        val savedArcs = json.encodeToString(ListSerializer(StoryArcRefDto.serializer()), arcs.map(CatalogSearchMapper::asStoryArcRefDto))
        val savedCharacters = json.encodeToString(ListSerializer(CharacterRefDto.serializer()), listOf(ComicBookMapper.asCharacterRefDto(batman)))

        // Then
        assertEquals(arcs, CatalogRecords.decodeStoryArcRefs(savedArcs))
        assertEquals(arcs, CatalogRecords.decodeStoryArcRefs(CatalogRecords.encodeStoryArcRefs(arcs)))
        assertEquals(listOf(batman), CatalogRecords.decodeCharacterRefs(savedCharacters))
        assertEquals(listOf(batman), CatalogRecords.decodeCharacterRefs(CatalogRecords.encodeCharacterRefs(listOf(batman))))
    }

    @Test
    fun testWhatTheCatalogLeftOutStaysLeftOut() {
        // Given
        val bare = comicBook.copy(
            title = null,
            coverDate = null,
            storeDate = null,
            summary = null,
            credits = emptyList(),
            storyArcs = emptyList(),
            upc = null,
            characters = null,
        )
        val lee = ComicBookCreator(ComicBookCreatorId(1), "Stan Lee", null, null, CalendarDate(1922, 12, 28), CalendarDate(2018, 11, 12))
        val unknown = lee.copy(birthDate = null, deathDate = null)

        // Then
        assertEquals(bare, CatalogRecords.decodeComicBook(CatalogRecords.encodeComicBook(bare)))
        listOf(lee, unknown).forEach { assertEquals(it, CatalogRecords.decodeComicBookCreator(CatalogRecords.encodeComicBookCreator(it))) }
    }
}
