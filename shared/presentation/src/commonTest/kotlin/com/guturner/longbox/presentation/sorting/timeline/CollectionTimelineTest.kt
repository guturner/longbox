package com.guturner.longbox.presentation.sorting.timeline

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookAlias
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.ComicBookIssueNumber
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSort
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSortField
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortLevel
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.StoryArcAliases
import com.guturner.longbox.presentation.Fixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CollectionTimelineTest {

    private var nextId = 0L

    private fun comic(
        sortName: String = "Batman",
        issue: String = "1",
        storeDate: CalendarDate? = null,
        coverDate: CalendarDate? = null,
        arc: String? = null,
    ): ComicBook = Fixtures.comicBook(++nextId, Fixtures.dcComicBookPublisher).let {
        it.copy(
            series = it.series.copy(sortName = sortName),
            issueNumber = ComicBookIssueNumber(issue),
            storeDate = storeDate,
            coverDate = coverDate,
            storyArcs = listOfNotNull(arc?.let { name -> StoryArcRef(StoryArcId(nextId), name) }),
        )
    }

    private fun entry(comic: ComicBook?): ComicBookCollectionEntry = Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("e${++nextId}"), comic)

    private fun sortBy(field: ComicBookCollectionSortField) = ComicBookCollectionSortSpec(listOf(ComicBookCollectionSortLevel(field)))

    @Test
    fun testWithoutAUserSortItReadsTheLibrarysOrder() {
        // Given: Show All Comics' default order, series then issue
        val entries = listOf(entry(comic("Batman")), entry(comic("Detective Comics")))

        // When
        val unsorted = CollectionTimeline.of(entries, sort = null)!!
        val noLevels = CollectionTimeline.of(entries, ComicBookCollectionSortSpec())!!

        // Then: series by letter
        assertEquals(ComicBookCollectionSortField.TITLE, unsorted.field)
        assertEquals(CollectionTimeline.Style.LETTERS, unsorted.style)
        assertEquals(listOf("B", "D"), unsorted.labels)
        assertEquals(unsorted, noLevels)
    }

    @Test
    fun testNewestReleasedFirstReadsAsYearsFallingBackOnTheCoverDate() {
        // Given
        val entries = listOf(
            entry(comic(storeDate = CalendarDate(2024, 1, 10))),
            entry(comic(coverDate = CalendarDate(1992, 8, 1))),
            entry(comic()),
        )

        // When
        val timeline = CollectionTimeline.of(entries, sort = null, librarySort = ComicBookCollectionSort.RELEASE_DATE_NEWEST)!!

        // Then
        assertEquals(CollectionTimeline.Style.RANGE, timeline.style)
        assertEquals(listOf("2024", "1992", null), timeline.labels)
    }

    @Test
    fun testRecentlyAddedReadsAsTheMonthsTheyWereAdded() {
        // Given: 2026-12-13 and 2026-11-02, UTC
        val entries = listOf(
            Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("dec"), comic(), addedAtEpochMillis = 1_797_120_000_000),
            Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("nov"), comic(), addedAtEpochMillis = 1_793_577_600_000),
        )

        // When
        val timeline = CollectionTimeline.of(entries, sort = null, librarySort = ComicBookCollectionSort.RECENTLY_ADDED)!!

        // Then
        assertNull(timeline.field)
        assertEquals(CollectionTimeline.Style.RANGE, timeline.style)
        assertEquals(listOf("Dec 2026", "Nov 2026"), timeline.labels)
        assertEquals("Jan 1970", CollectionTimeline.addedMonthOf(0))
        assertEquals("Dec 1969", CollectionTimeline.addedMonthOf(-1))
    }

    @Test
    fun testALetterThatComesRoundAgainIsItsOwnSegment() {
        // Given: loose comics A to Z, then boxed ones A to Z again, as Show All Comics files them
        val timeline = CollectionTimeline(ComicBookCollectionSortField.TITLE, listOf("A", "B", "B", "A", "B"))

        // Then
        assertEquals(
            listOf(
                CollectionTimeline.Section("A", 0, 1),
                CollectionTimeline.Section("B", 1, 3),
                CollectionTimeline.Section("A", 3, 4),
                CollectionTimeline.Section("B", 4, 5),
            ),
            timeline.sections,
        )
        assertEquals(listOf(0, 1, 1, 2, 3), (0..4).map(timeline::sectionAt))
    }

    @Test
    fun testNoTimelineWithNothingToShow() {
        assertNull(CollectionTimeline.of(emptyList(), sortBy(ComicBookCollectionSortField.TITLE)))
    }

    @Test
    fun testTitlesReadAsLettersWithEachLettersFirstComic() {
        // Given: in grid order, with an unresolved scan last
        val entries = listOf(
            entry(comic("Aquaman")),
            entry(comic("Batman")),
            entry(comic("batgirl")),
            entry(comic("Detective Comics")),
            entry(null),
        )

        // When
        val timeline = CollectionTimeline.of(entries, sortBy(ComicBookCollectionSortField.TITLE))!!

        // Then
        assertEquals(CollectionTimeline.Style.LETTERS, timeline.style)
        assertEquals(listOf("A", "B", "B", "D", null), timeline.labels)
        assertEquals(
            listOf(CollectionTimeline.Section("A", 0, 1), CollectionTimeline.Section("B", 1, 3), CollectionTimeline.Section("D", 3, 4)),
            timeline.sections,
        )
    }

    @Test
    fun testEachComicIsInItsLettersSegment() {
        // Given: Batman, Batgirl, Dark Knight, Two-Face, then an unresolved scan
        val timeline = CollectionTimeline(ComicBookCollectionSortField.TITLE, listOf("B", "B", "D", "T", "T", null))

        // Then
        assertEquals(listOf(0, 0, 1, 2, 2, null), (0..5).map(timeline::sectionAt))
        assertNull(timeline.sectionAt(99))
        assertEquals(listOf(2, 3, 5), (0..2).map(timeline::endOf))
    }

    @Test
    fun testOnlyTheTopLevelCounts() {
        // Given: sorted by title, then issue
        val sort = ComicBookCollectionSortSpec(
            listOf(
                ComicBookCollectionSortLevel(ComicBookCollectionSortField.TITLE),
                ComicBookCollectionSortLevel(ComicBookCollectionSortField.ISSUE_NUMBER),
            ),
        )

        // Then
        assertEquals(ComicBookCollectionSortField.TITLE, CollectionTimeline.of(listOf(entry(comic())), sort)!!.field)
    }

    @Test
    fun testIssueNumbersReadAsARangeFromFirstToLast() {
        // Given
        val entries = listOf(entry(comic(issue = "5")), entry(comic(issue = "12")), entry(comic(issue = "297")), entry(null))

        // When
        val timeline = CollectionTimeline.of(entries, sortBy(ComicBookCollectionSortField.ISSUE_NUMBER))!!

        // Then
        assertEquals(CollectionTimeline.Style.RANGE, timeline.style)
        assertEquals("5", timeline.first)
        assertEquals("297", timeline.last)
        assertEquals("12", timeline.labelAt(1))
        assertNull(timeline.labelAt(3))
        assertNull(timeline.labelAt(99))
    }

    @Test
    fun testDatesReadAsARangeOfYears() {
        // Given
        val entries = listOf(
            entry(comic(storeDate = CalendarDate(1992, 6, 3), coverDate = CalendarDate(1992, 8, 1))),
            entry(comic(storeDate = CalendarDate(2024, 1, 10), coverDate = CalendarDate(2024, 3, 1))),
        )

        // When
        val released = CollectionTimeline.of(entries, sortBy(ComicBookCollectionSortField.RELEASE_DATE))!!
        val covered = CollectionTimeline.of(entries, sortBy(ComicBookCollectionSortField.COVER_DATE))!!

        // Then
        assertEquals(CollectionTimeline.Style.RANGE, released.style)
        assertEquals(listOf("1992", "2024"), released.labels)
        assertEquals(listOf("1992", "2024"), covered.labels)
    }

    @Test
    fun testNamesThatStartWithADigitOrSymbolFileUnderHash() {
        assertEquals("#", CollectionTimeline.initialOf("100 Bullets"))
        assertEquals("#", CollectionTimeline.initialOf("'Mazing Man"))
        assertEquals("W", CollectionTimeline.initialOf("  wonder Woman"))
        assertNull(CollectionTimeline.initialOf("   "))
    }

    @Test
    fun testEveryNameFieldReadsAsItsInitial() {
        // Given
        val withArc = entry(comic(arc = "Knightfall"))

        // Then
        val aliases = StoryArcAliases.NONE
        assertEquals("K", CollectionTimeline.labelOf(withArc, ComicBookCollectionSortField.EVENT, aliases))
        assertEquals("K", CollectionTimeline.labelOf(withArc, ComicBookCollectionSortField.EVENT_ALIAS, aliases))
        assertEquals("D", CollectionTimeline.labelOf(withArc, ComicBookCollectionSortField.PUBLISHER, aliases))
        assertEquals("C", CollectionTimeline.labelOf(withArc, ComicBookCollectionSortField.COVER, aliases))
        assertNull(CollectionTimeline.labelOf(withArc, ComicBookCollectionSortField.WRITER, aliases))
        assertNull(CollectionTimeline.labelOf(withArc, ComicBookCollectionSortField.ARTIST, aliases))
    }

    @Test
    fun testAliasFieldsReadByTheAliasElseTheCatalogs() {
        // Given: one comic with the user's own title and number (FEAT-48), one without
        val aliased = entry(comic(sortName = "Batman", issue = "1")).copy(alias = ComicBookAlias("Detective", "0.5"))
        val plain = entry(comic(sortName = "Batman", issue = "7"))

        // When
        val byTitle = CollectionTimeline.of(listOf(aliased, plain), sortBy(ComicBookCollectionSortField.TITLE_ALIAS))!!
        val byIssue = CollectionTimeline.of(listOf(aliased, plain), sortBy(ComicBookCollectionSortField.ISSUE_NUMBER_ALIAS))!!

        // Then: titles as letters, issue numbers as a range
        assertEquals(listOf("D", "B"), byTitle.labels)
        assertEquals(CollectionTimeline.Style.LETTERS, byTitle.style)
        assertEquals(listOf("0.5", "7"), byIssue.labels)
        assertEquals(CollectionTimeline.Style.RANGE, byIssue.style)
        assertNull(CollectionTimeline.labelOf(entry(null), ComicBookCollectionSortField.TITLE_ALIAS, StoryArcAliases.NONE))
    }

    @Test
    fun testEverySortFieldHasAStyle() {
        val ranges = setOf(
            ComicBookCollectionSortField.ISSUE_NUMBER,
            ComicBookCollectionSortField.ISSUE_NUMBER_ALIAS,
            ComicBookCollectionSortField.RELEASE_DATE,
            ComicBookCollectionSortField.COVER_DATE,
        )
        ComicBookCollectionSortField.entries.forEach { field ->
            val expected = if (field in ranges) CollectionTimeline.Style.RANGE else CollectionTimeline.Style.LETTERS
            assertEquals(expected, CollectionTimeline(field, emptyList()).style, field.name)
        }
    }
}
