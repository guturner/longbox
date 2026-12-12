package com.guturner.longbox.server.collecting.clients.metron.mappers

import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.crediting.constants.ComicBookCreatorRole
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.server.Fixtures
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronArc
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronBasicSeries
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronCreator
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronCredit
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronGeneric
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronIssue
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronIssueListItem
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronIssueSeries
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronSeriesListItem
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronVariant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MetronMapperTest {

    private val issue = MetronIssue(
        id = 140_000,
        publisher = MetronGeneric(2, "DC Comics"),
        series = MetronIssueSeries(9000, "Absolute Batman", "", 1, 2024),
        number = "1",
        name = listOf("The Zoo, Part One"),
        storeDate = "2024-10-09",
        coverDate = "2024-12-01",
        upc = "76194138548000111",
        desc = "A new Batman.",
        image = "https://static.metron.cloud/media/issue/a.jpg",
        arcs = listOf(MetronGeneric(77, "The Zoo")),
        credits = listOf(
            MetronCredit(10, "Scott Snyder", listOf(MetronGeneric(1, "Writer"))),
            MetronCredit(11, "Nick Dragotta", listOf(MetronGeneric(2, "Artist"), MetronGeneric(3, "Cover"))),
            MetronCredit(12, "Frank Martin", listOf(MetronGeneric(4, "Colorist"))),
        ),
        variants = listOf(MetronVariant("Cover B Jim Lee", "76194138548000121", "https://static.metron.cloud/b.jpg")),
    )

    @Test
    fun testMapsIssueDetail() {
        // When
        val comic = MetronMapper.asComicBook(issue)

        // Then
        assertEquals("Absolute Batman (2024) #1", comic.displayTitle)
        assertEquals("Absolute Batman", comic.series.sortName) // blank sort_name falls back to name
        assertEquals("2024-10-09", comic.storeDate.toString())
        assertEquals("The Zoo, Part One", comic.title)
        assertEquals(listOf("Scott Snyder"), comic.writers.map { it.name })
        assertEquals(listOf("Nick Dragotta"), comic.artists.map { it.name })
        assertEquals(listOf("Nick Dragotta"), comic.coverArtists.map { it.name })
        assertEquals(setOf(ComicBookCreatorRole.COLORIST), comic.credits.single { it.comicBookCreator.name == "Frank Martin" }.roles)
        assertEquals(listOf("The Zoo"), comic.storyArcs.map { it.name })
        assertEquals("Cover B Jim Lee", comic.variantCovers.single().name)
    }

    @Test
    fun testCoverAAndIssueCarryTheIssueUpc() {
        // When
        val comic = MetronMapper.asComicBook(issue)

        // Then: Cover A's UPC is what an owned Cover A scan is matched against
        assertEquals("76194138548000111", comic.upc)
        assertEquals("76194138548000111", comic.coverA.upc)
        assertEquals("https://static.metron.cloud/media/issue/a.jpg", comic.coverA.imageUrl)
        assertEquals("76194138548000121", comic.variantCovers.single().upc)
    }

    @Test
    fun testSortNameIsKeptWhenMetronProvidesOne() {
        // Given
        val withSortName = issue.copy(series = issue.series.copy(name = "The Flash", sortName = "Flash"))

        // When / Then: "The Flash" files under F
        assertEquals("Flash", MetronMapper.asComicBook(withSortName).series.sortName)
    }

    @Test
    fun testCollectionTitleIsUsedWhenThereIsNoStoryTitle() {
        // Given: a trade paperback, which has a collection title but no story titles
        val trade = issue.copy(name = emptyList(), title = "Absolute Batman Vol. 1: The Zoo")

        // When / Then
        assertEquals("Absolute Batman Vol. 1: The Zoo", MetronMapper.asComicBook(trade).title)
    }

    @Test
    fun testBlankTextFieldsBecomeNull() {
        // Given: Metron sends empty strings rather than leaving fields out
        val sparse = issue.copy(name = listOf(""), title = "", desc = "", upc = "")

        // When
        val comic = MetronMapper.asComicBook(sparse)

        // Then: null, so the app shows nothing rather than an empty heading
        assertNull(comic.title)
        assertNull(comic.summary)
        assertNull(comic.upc)
        assertNull(comic.coverA.upc)
    }

    @Test
    fun testUnnamedVariantsAreNumbered() {
        // Given
        val withUnnamedVariants = issue.copy(variants = listOf(MetronVariant(name = "", upc = ""), MetronVariant(name = " ", upc = "76194138548000131")))

        // When
        val variants = MetronMapper.asComicBook(withUnnamedVariants).variantCovers

        // Then
        assertEquals(listOf("Variant 1", "Variant 2"), variants.map { it.name })
        assertNull(variants[0].upc)
    }

    @Test
    fun testRepeatedCreditsForOneCreatorAreMerged() {
        // Given: Metron lists one credit row per role
        val splitCredits = issue.copy(
            credits = listOf(
                MetronCredit(11, "Nick Dragotta", listOf(MetronGeneric(2, "Artist"))),
                MetronCredit(11, "Nick Dragotta", listOf(MetronGeneric(3, "Cover"))),
            ),
        )

        // When
        val credits = MetronMapper.asComicBook(splitCredits).credits

        // Then: one creator, every role
        assertEquals(1, credits.size)
        assertEquals(ComicBookCreatorId(11), credits.single().comicBookCreator.id)
        assertEquals(setOf(ComicBookCreatorRole.ARTIST, ComicBookCreatorRole.COVER_ARTIST), credits.single().roles)
    }

    @Test
    fun testCatalogRoleNamesAreNormalized() {
        // Given: the role names Metron actually uses, plus one this app doesn't model
        val credits = issue.copy(
            credits = listOf(
                MetronCredit(20, "A", listOf(MetronGeneric(1, "Script"))),
                MetronCredit(21, "B", listOf(MetronGeneric(2, "Colourist"))),
                MetronCredit(22, "C", listOf(MetronGeneric(3, "Editor In Chief"))),
                MetronCredit(23, "D", listOf(MetronGeneric(4, "Production"))),
            ),
        )

        // When
        val roles = MetronMapper.asComicBook(credits).credits.associate { it.comicBookCreator.name to it.roles }

        // Then
        assertEquals(
            mapOf(
                "A" to setOf(ComicBookCreatorRole.WRITER),
                "B" to setOf(ComicBookCreatorRole.COLORIST),
                "C" to setOf(ComicBookCreatorRole.EDITOR),
                "D" to setOf(ComicBookCreatorRole.OTHER),
            ),
            roles,
        )
    }

    @Test
    fun testUnreadableDatesBecomeNull() {
        // Given
        val badDates = issue.copy(storeDate = "TBD", coverDate = "2024-13-01")

        // When
        val comic = MetronMapper.asComicBook(badDates)

        // Then: treated as unknown rather than failing the whole lookup
        assertNull(comic.storeDate)
        assertNull(comic.coverDate)
    }

    @Test
    fun testMapsReleaseListItemWithCallersPublisher() {
        // Given: release lists carry no publisher or credits
        val item = MetronIssueListItem(
            id = 150_000,
            number = "2",
            coverDate = "2025-01-01",
            storeDate = "2024-11-13",
            image = "https://static.metron.cloud/c.jpg",
            series = MetronBasicSeries(9000, "Absolute Batman", volume = 1, yearBegan = 2024),
        )

        // When
        val comic = MetronMapper.asReleaseComic(item, Fixtures.dcComicBookPublisher)

        // Then
        assertEquals(Fixtures.dcComicBookPublisher, comic.publisher)
        assertEquals("Absolute Batman (2024) #2", comic.displayTitle)
        assertEquals("Absolute Batman", comic.series.sortName)
        assertEquals(CalendarDate(2024, 11, 13), comic.storeDate)
        assertEquals("https://static.metron.cloud/c.jpg", comic.coverA.imageUrl)
        assertTrue(comic.credits.isEmpty())
        assertNull(comic.upc)
    }

    @Test
    fun testMapsCreator() {
        // Given
        val dto = MetronCreator(id = 10, name = "Scott Snyder", desc = "Writer.", image = "https://static.metron.cloud/s.jpg", birth = "1976-01-01")

        // When
        val creator = MetronMapper.asCreator(dto)

        // Then
        assertEquals(ComicBookCreatorId(10), creator.id)
        assertEquals("Writer.", creator.bio)
        assertEquals(CalendarDate(1976, 1, 1), creator.birthDate)
        assertNull(creator.deathDate)
    }

    @Test
    fun testCreatorWithoutBioHasNullBio() {
        // When
        val creator = MetronMapper.asCreator(MetronCreator(id = 10, name = "Scott Snyder", desc = ""))

        // Then
        assertNull(creator.bio)
    }

    @Test
    fun testMapsStoryArc() {
        // When
        val arc = MetronMapper.asStoryArc(MetronArc(id = 77, name = "The Zoo", desc = "", image = null))

        // Then
        assertEquals(StoryArcId(77), arc.id)
        assertEquals("The Zoo", arc.name)
        assertNull(arc.description)
    }

    @Test
    fun testMapsPublisher() {
        // When
        val publisher = MetronMapper.asPublisher(MetronGeneric(7, "Image"))

        // Then
        assertEquals(PublisherId(7), publisher.id)
        assertEquals("Image", publisher.name)
    }

    @Test
    fun testMapsSeriesSummary() {
        // When
        val summary = MetronMapper.asSeriesSummary(
            MetronSeriesListItem(id = 500, series = "Saga (2012)", yearBegan = 2012, issueCount = 72, publisher = MetronGeneric(7, "Image")),
        )

        // Then
        assertEquals(ComicBookSeriesSummary(ComicBookSeriesId(500), "Saga (2012)", ComicBookPublisher(PublisherId(7), "Image"), 2012, 72), summary)
    }

    @Test
    fun testSeriesSummaryWithoutPublisherIsDropped() {
        // When
        val summary = MetronMapper.asSeriesSummary(MetronSeriesListItem(id = 501, series = "Saga Companion (2024)"))

        // Then
        assertNull(summary)
    }
}
