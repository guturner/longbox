package com.guturner.longbox.contract.collecting.mappers

import com.guturner.longbox.contract.collecting.dtos.CharacterRefDto
import com.guturner.longbox.contract.collecting.dtos.ComicBookCoverDto
import com.guturner.longbox.contract.collecting.dtos.ComicBookDto
import com.guturner.longbox.contract.collecting.dtos.ComicBookSeriesDto
import com.guturner.longbox.contract.crediting.dtos.ComicBookCreatorCreditDto
import com.guturner.longbox.contract.crediting.dtos.ComicBookCreatorRefDto
import com.guturner.longbox.contract.crediting.dtos.ComicBookPublisherDto
import com.guturner.longbox.contract.sorting.dtos.StoryArcRefDto
import com.guturner.longbox.domain.collecting.entities.CharacterRef
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.collecting.entities.ComicBookIssueNumber
import com.guturner.longbox.domain.collecting.entities.ComicBookSeries
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.CharacterId
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.crediting.constants.ComicBookCreatorRole
import com.guturner.longbox.domain.crediting.entities.ComicBookCreatorCredit
import com.guturner.longbox.domain.crediting.entities.ComicBookCreatorRef
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ComicBookMapperTest {

    private val comicBook = ComicBook(
        id = ComicBookId(1),
        publisher = ComicBookPublisher(PublisherId(2), "DC Comics"),
        series = ComicBookSeries(ComicBookSeriesId(3), "The Absolute Batman", "Absolute Batman", 1, 2024),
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

    @Test
    fun testAsComicBookDto() {
        // Given / When
        val comicBookDto = ComicBookMapper.asComicBookDto(comicBook)

        // Then
        assertEquals(1L, comicBookDto.id)
        assertEquals(2L, comicBookDto.publisher.id)
        assertEquals("DC Comics", comicBookDto.publisher.name)
        assertEquals(3L, comicBookDto.series.id)
        assertEquals("The Absolute Batman", comicBookDto.series.name)
        assertEquals("Absolute Batman", comicBookDto.series.sortName)
        assertEquals(1, comicBookDto.series.volume)
        assertEquals(2024, comicBookDto.series.yearBegan)
        assertEquals("1", comicBookDto.issueNumber)
        assertEquals("The Zoo, Part One", comicBookDto.title)
        assertEquals("2024-12-01", comicBookDto.coverDate)
        assertEquals("2024-10-09", comicBookDto.storeDate)
        assertEquals("A new Batman for a new world.", comicBookDto.summary)
        assertEquals("Cover A", comicBookDto.coverA.name)
        assertEquals("https://static.metron.cloud/a.jpg", comicBookDto.coverA.imageUrl)
        assertEquals("76194138525000111", comicBookDto.coverA.upc)
        assertEquals(listOf("Cover B Jim Lee Variant"), comicBookDto.variantCovers.map { it.name })
        assertEquals(listOf(4L, 5L), comicBookDto.credits.map { it.comicBookCreator.id })
        assertEquals(listOf("Scott Snyder", "Nick Dragotta"), comicBookDto.credits.map { it.comicBookCreator.name })
        assertEquals(listOf("WRITER"), comicBookDto.credits[0].roles)
        assertEquals(setOf("ARTIST", "COVER_ARTIST"), comicBookDto.credits[1].roles.toSet())
        assertEquals(6L, comicBookDto.storyArcs.single().id)
        assertEquals("The Zoo", comicBookDto.storyArcs.single().name)
        assertEquals("76194138525000111", comicBookDto.upc)
    }

    @Test
    fun testAsComicBookDtoWithMinimalComicBook() {
        // Given: an issue Metron knows little about yet
        val minimalComicBook = comicBook.copy(
            title = null, coverDate = null, storeDate = null, summary = null,
            coverA = ComicBookCover("Cover A", null, null),
            variantCovers = emptyList(), credits = emptyList(), storyArcs = emptyList(), upc = null,
        )

        // When
        val comicBookDto = ComicBookMapper.asComicBookDto(minimalComicBook)

        // Then
        assertNull(comicBookDto.title)
        assertNull(comicBookDto.coverDate)
        assertNull(comicBookDto.storeDate)
        assertNull(comicBookDto.summary)
        assertNull(comicBookDto.coverA.imageUrl)
        assertNull(comicBookDto.coverA.upc)
        assertTrue(comicBookDto.variantCovers.isEmpty())
        assertTrue(comicBookDto.credits.isEmpty())
        assertTrue(comicBookDto.storyArcs.isEmpty())
        assertNull(comicBookDto.upc)
    }

    @Test
    fun testAsComicBook() {
        // Given
        val comicBookDto = ComicBookDto(
            id = 1,
            publisher = ComicBookPublisherDto(2, "DC Comics"),
            series = ComicBookSeriesDto(3, "The Absolute Batman", "Absolute Batman", 1, 2024),
            issueNumber = "1",
            title = "The Zoo, Part One",
            coverDate = "2024-12-01",
            storeDate = "2024-10-09",
            summary = "A new Batman for a new world.",
            coverA = ComicBookCoverDto("Cover A", "https://static.metron.cloud/a.jpg", "76194138525000111"),
            variantCovers = listOf(ComicBookCoverDto("Cover B Jim Lee Variant", null, "76194138525000121")),
            credits = listOf(
                ComicBookCreatorCreditDto(ComicBookCreatorRefDto(4, "Scott Snyder"), listOf("WRITER")),
                ComicBookCreatorCreditDto(ComicBookCreatorRefDto(5, "Nick Dragotta"), listOf("ARTIST", "COVER_ARTIST")),
            ),
            storyArcs = listOf(StoryArcRefDto(6, "The Zoo")),
            upc = "76194138525000111",
        )

        // When
        val mapped = ComicBookMapper.asComicBook(comicBookDto)

        // Then
        assertEquals(ComicBookId(1), mapped.id)
        assertEquals(ComicBookPublisher(PublisherId(2), "DC Comics"), mapped.publisher)
        assertEquals(ComicBookSeries(ComicBookSeriesId(3), "The Absolute Batman", "Absolute Batman", 1, 2024), mapped.series)
        assertEquals(ComicBookIssueNumber("1"), mapped.issueNumber)
        assertEquals("The Zoo, Part One", mapped.title)
        assertEquals(CalendarDate(2024, 12, 1), mapped.coverDate)
        assertEquals(CalendarDate(2024, 10, 9), mapped.storeDate)
        assertEquals("A new Batman for a new world.", mapped.summary)
        assertEquals(ComicBookCover("Cover A", "https://static.metron.cloud/a.jpg", "76194138525000111"), mapped.coverA)
        assertEquals(listOf(ComicBookCover("Cover B Jim Lee Variant", null, "76194138525000121")), mapped.variantCovers)
        assertEquals(listOf("Scott Snyder"), mapped.writers.map { it.name })
        assertEquals(setOf(ComicBookCreatorRole.ARTIST, ComicBookCreatorRole.COVER_ARTIST), mapped.credits[1].roles)
        assertEquals(listOf(StoryArcRef(StoryArcId(6), "The Zoo")), mapped.storyArcs)
        assertEquals("76194138525000111", mapped.upc)
    }

    @Test
    fun testAsComicBookWithOnlyRequiredFields() {
        // Given: everything optional left off the wire
        val comicBookDto = ComicBookDto(
            id = 1,
            publisher = ComicBookPublisherDto(2, "DC Comics"),
            series = ComicBookSeriesDto(3, "The Absolute Batman", "Absolute Batman", 1, 2024),
            issueNumber = "1",
            coverA = ComicBookCoverDto("Cover A"),
        )

        // When
        val mapped = ComicBookMapper.asComicBook(comicBookDto)

        // Then
        assertNull(mapped.title)
        assertNull(mapped.coverDate)
        assertNull(mapped.storeDate)
        assertNull(mapped.summary)
        assertEquals(ComicBookCover("Cover A", null, null), mapped.coverA)
        assertTrue(mapped.variantCovers.isEmpty())
        assertTrue(mapped.credits.isEmpty())
        assertTrue(mapped.storyArcs.isEmpty())
        assertNull(mapped.upc)
    }

    @Test
    fun testAsComicBookParsesTimestampDates() {
        // Given: dates sent with a time component
        val comicBookDto = ComicBookMapper.asComicBookDto(comicBook).copy(coverDate = "2024-12-01T00:00:00Z", storeDate = "2024-10-09T05:00:00-04:00")

        // When
        val mapped = ComicBookMapper.asComicBook(comicBookDto)

        // Then: only the calendar day is kept
        assertEquals(CalendarDate(2024, 12, 1), mapped.coverDate)
        assertEquals(CalendarDate(2024, 10, 9), mapped.storeDate)
    }

    @Test
    fun testAsComicBookDropsUnreadableDates() {
        // Given: an impossible day and a placeholder instead of a date
        val comicBookDto = ComicBookMapper.asComicBookDto(comicBook).copy(coverDate = "2024-02-30", storeDate = "TBD")

        // When
        val mapped = ComicBookMapper.asComicBook(comicBookDto)

        // Then: treated as unknown, not a crash
        assertNull(mapped.coverDate)
        assertNull(mapped.storeDate)
    }

    @Test
    fun testAsComicBookDropsUnknownCreatorRoles() {
        // Given: a role this client doesn't know, and one in the wrong case
        val comicBookDto = ComicBookMapper.asComicBookDto(comicBook).copy(
            credits = listOf(ComicBookCreatorCreditDto(ComicBookCreatorRefDto(4, "Scott Snyder"), listOf("WRITER", "SHOWRUNNER", "editor"))),
        )

        // When
        val mapped = ComicBookMapper.asComicBook(comicBookDto)

        // Then: only exact enum names are kept
        assertEquals(setOf(ComicBookCreatorRole.WRITER), mapped.credits.single().roles)
    }

    @Test
    fun testAsComicBookKeepsCreditWhenNoRolesAreKnown() {
        // Given
        val comicBookDto = ComicBookMapper.asComicBookDto(comicBook).copy(
            credits = listOf(ComicBookCreatorCreditDto(ComicBookCreatorRefDto(7, "Jane Doe"), listOf("SHOWRUNNER"))),
        )

        // When
        val mapped = ComicBookMapper.asComicBook(comicBookDto)

        // Then: the creator is still credited, just with no roles
        assertEquals(ComicBookCreatorRef(ComicBookCreatorId(7), "Jane Doe"), mapped.credits.single().comicBookCreator)
        assertTrue(mapped.credits.single().roles.isEmpty())
    }

    @Test
    fun testAsComicBookCollapsesDuplicateRoles() {
        // Given
        val comicBookDto = ComicBookMapper.asComicBookDto(comicBook).copy(
            credits = listOf(ComicBookCreatorCreditDto(ComicBookCreatorRefDto(4, "Scott Snyder"), listOf("WRITER", "WRITER"))),
        )

        // When
        val mapped = ComicBookMapper.asComicBook(comicBookDto)

        // Then
        assertEquals(setOf(ComicBookCreatorRole.WRITER), mapped.credits.single().roles)
    }

    @Test
    fun testIssueNumberIsPassedThroughUnchanged() {
        // Given: issue "numbers" that aren't numbers
        for (raw in listOf("½", "Annual 1", "1.MU", "-1", "0")) {
            val withIssueNumber = comicBook.copy(issueNumber = ComicBookIssueNumber(raw))

            // When
            val comicBookDto = ComicBookMapper.asComicBookDto(withIssueNumber)
            val mapped = ComicBookMapper.asComicBook(comicBookDto)

            // Then
            assertEquals(raw, comicBookDto.issueNumber)
            assertEquals(ComicBookIssueNumber(raw), mapped.issueNumber)
        }
    }

    @Test
    fun testRoundTripPreservesComicBook() {
        // Given / When: server → wire → client
        val roundTripped = ComicBookMapper.asComicBook(ComicBookMapper.asComicBookDto(comicBook))

        // Then: covers, credit order, role sets, dates and story arcs all survive
        assertEquals(comicBook, roundTripped)
    }

    @Test
    fun testCharactersRoundTripWithTheirCatalog() {
        // Given (FEAT-49)
        val cast = listOf(CharacterRef(CharacterId(1), "Batman"), CharacterRef(CharacterId(1699, IntegrationId.COMICVINE), "Alfred Pennyworth"))

        // When
        val dto = ComicBookMapper.asComicBookDto(comicBook.copy(characters = cast))

        // Then: Metron's travel without a source, as arcs do
        assertEquals(listOf(CharacterRefDto(1, "Batman"), CharacterRefDto(1699, "Alfred Pennyworth", "comicvine")), dto.characters)
        assertEquals(cast, ComicBookMapper.asComicBook(dto).characters)
    }

    @Test
    fun testNoCharactersYetStaysNoCharactersYet() {
        // Then: not looked up isn't the same as a cast of nobody
        assertNull(ComicBookMapper.asComicBookDto(comicBook.copy(characters = null)).characters)
        assertEquals(emptyList(), ComicBookMapper.asComicBookDto(comicBook.copy(characters = emptyList())).characters)
    }

    @Test
    fun testAComicCachedBeforeCharactersHasNone() {
        // Given: a payload as written before FEAT-49, with no characters field at all
        val json = Json.encodeToString(ComicBookDto.serializer(), ComicBookMapper.asComicBookDto(comicBook.copy(characters = null)))

        // When
        val read = ComicBookMapper.asComicBook(Json.decodeFromString(ComicBookDto.serializer(), json))

        // Then
        assertTrue("characters" !in json)
        assertNull(read.characters)
    }
}
