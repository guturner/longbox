package com.guturner.longbox.domain.sorting.entities

import com.guturner.longbox.domain.Fixtures.absoluteBatmanComicBookSeries
import com.guturner.longbox.domain.Fixtures.absolutePowerStoryArc
import com.guturner.longbox.domain.Fixtures.batmanComicBookSeries
import com.guturner.longbox.domain.Fixtures.comicBook
import com.guturner.longbox.domain.Fixtures.comicBookCollectionEntry
import com.guturner.longbox.domain.Fixtures.dragottaComicBookCreator
import com.guturner.longbox.domain.Fixtures.janinComicBookCreator
import com.guturner.longbox.domain.Fixtures.kingComicBookCreator
import com.guturner.longbox.domain.Fixtures.marvelComicBookPublisher
import com.guturner.longbox.domain.Fixtures.penciller
import com.guturner.longbox.domain.Fixtures.snyderComicBookCreator
import com.guturner.longbox.domain.Fixtures.writer
import com.guturner.longbox.domain.Fixtures.xMenComicBookSeries
import com.guturner.longbox.domain.collecting.entities.ComicBookAlias
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSortField
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import kotlinx.coroutines.flow.map
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ComicBookCollectionSortSpecTest {

    private fun spec(vararg levels: Pair<ComicBookCollectionSortField, Boolean>) =
        ComicBookCollectionSortSpec(levels.map { (field, ascending) -> ComicBookCollectionSortLevel(field, ascending) })

    private fun List<ComicBookCollectionEntry>.sortedBy(spec: ComicBookCollectionSortSpec) = sortedWith(spec.comparator()!!).map { it.id.value }

    @Test
    fun testEmptySpecHasNoComparator() {
        // When / Then: no user sort, so the query's own sort applies
        assertNull(ComicBookCollectionSortSpec().comparator())
    }

    @Test
    fun testTitleSortsBySortNameIgnoringCase() {
        // Given: "x-Men" lower-cased on purpose; it must still file after "Batman"
        val entries = listOf(
            comicBookCollectionEntry(comicBook(1, xMenComicBookSeries.copy(sortName = "x-Men"), "1"), addedAtMillis = 1),
            comicBookCollectionEntry(comicBook(2, batmanComicBookSeries, "1"), addedAtMillis = 2),
            comicBookCollectionEntry(comicBook(3, absoluteBatmanComicBookSeries, "1"), addedAtMillis = 3),
        )

        // When / Then
        assertEquals(listOf("e3", "e2", "e1"), entries.sortedBy(spec(ComicBookCollectionSortField.TITLE to true)))
    }

    @Test
    fun testUnresolvedEntriesStillSortLastWhenDescending() {
        // Given
        val entries = listOf(
            comicBookCollectionEntry(null, addedAtMillis = 1),
            comicBookCollectionEntry(comicBook(2, absoluteBatmanComicBookSeries, "1"), addedAtMillis = 2),
            comicBookCollectionEntry(comicBook(3, xMenComicBookSeries, "1"), addedAtMillis = 3),
        )

        // When / Then: Z→A reverses the titles, but a comic with no title doesn't jump to the top
        assertEquals(listOf("e3", "e2", "e1"), entries.sortedBy(spec(ComicBookCollectionSortField.TITLE to false)))
    }

    @Test
    fun testUndatedComicsStayLastWhenNewestFirst() {
        // Given
        val entries = listOf(
            comicBookCollectionEntry(comicBook(1, batmanComicBookSeries, "1"), addedAtMillis = 1),
            comicBookCollectionEntry(comicBook(2, batmanComicBookSeries, "2", storeDate = CalendarDate(2024, 10, 9)), addedAtMillis = 2),
            comicBookCollectionEntry(comicBook(3, batmanComicBookSeries, "3", storeDate = CalendarDate(2024, 11, 13)), addedAtMillis = 3),
        )

        // When / Then
        assertEquals(listOf("e3", "e2", "e1"), entries.sortedBy(spec(ComicBookCollectionSortField.RELEASE_DATE to false)))
    }

    @Test
    fun testIssueNumbersSortNumericallyNotAlphabetically() {
        // Given
        val entries = listOf(
            comicBookCollectionEntry(comicBook(1, batmanComicBookSeries, "10"), addedAtMillis = 1),
            comicBookCollectionEntry(comicBook(2, batmanComicBookSeries, "2"), addedAtMillis = 2),
            comicBookCollectionEntry(comicBook(3, batmanComicBookSeries, "Annual 1"), addedAtMillis = 3),
        )

        // When / Then: 2 before 10, textual numbers last
        assertEquals(listOf("e2", "e1", "e3"), entries.sortedBy(spec(ComicBookCollectionSortField.ISSUE_NUMBER to true)))
    }

    @Test
    fun testLaterLevelsBreakTies() {
        // Given: two series, two issues each, added in scrambled order
        val entries = listOf(
            comicBookCollectionEntry(comicBook(1, batmanComicBookSeries, "1"), addedAtMillis = 1),
            comicBookCollectionEntry(comicBook(2, absoluteBatmanComicBookSeries, "2"), addedAtMillis = 2),
            comicBookCollectionEntry(comicBook(3, batmanComicBookSeries, "2"), addedAtMillis = 3),
            comicBookCollectionEntry(comicBook(4, absoluteBatmanComicBookSeries, "1"), addedAtMillis = 4),
        )

        // When: title A→Z, then issue number high→low
        val sorted = entries.sortedBy(spec(ComicBookCollectionSortField.TITLE to true, ComicBookCollectionSortField.ISSUE_NUMBER to false))

        // Then
        assertEquals(listOf("e2", "e4", "e3", "e1"), sorted)
    }

    @Test
    fun testWriterSortsByFirstCreditedWriter() {
        // Given
        val entries = listOf(
            comicBookCollectionEntry(comicBook(1, batmanComicBookSeries, "1", credits = listOf(writer(kingComicBookCreator))), addedAtMillis = 1),
            comicBookCollectionEntry(comicBook(2, absoluteBatmanComicBookSeries, "1", credits = listOf(writer(snyderComicBookCreator))), addedAtMillis = 2),
            comicBookCollectionEntry(comicBook(3, xMenComicBookSeries, "1"), addedAtMillis = 3),
        )

        // When / Then: "scott snyder" < "tom king"; no writer goes last
        assertEquals(listOf("e2", "e1", "e3"), entries.sortedBy(spec(ComicBookCollectionSortField.WRITER to true)))
    }

    @Test
    fun testArtistSortsByFirstInteriorArtist() {
        // Given
        val entries = listOf(
            comicBookCollectionEntry(comicBook(1, batmanComicBookSeries, "1", credits = listOf(penciller(janinComicBookCreator))), addedAtMillis = 1),
            comicBookCollectionEntry(
                comicBook(2, absoluteBatmanComicBookSeries, "1", credits = listOf(penciller(dragottaComicBookCreator))),
                addedAtMillis = 2,
            ),
        )

        // When / Then: "mikel janín" < "nick dragotta"
        assertEquals(listOf("e1", "e2"), entries.sortedBy(spec(ComicBookCollectionSortField.ARTIST to true)))
    }

    @Test
    fun testEventAliasSortsByTheUsersNamesForArcs() {
        // Given: "Absolute Power" files before "Knightfall" by name, but its alias files after it
        val knightfall = StoryArcRef(StoryArcId(42), "Knightfall")
        val entries = listOf(
            comicBookCollectionEntry(comicBook(1, batmanComicBookSeries, "1", arcs = listOf(knightfall)), addedAtMillis = 1),
            comicBookCollectionEntry(comicBook(2, batmanComicBookSeries, "2"), addedAtMillis = 2),
            comicBookCollectionEntry(comicBook(3, batmanComicBookSeries, "3", arcs = listOf(absolutePowerStoryArc)), addedAtMillis = 3),
        )
        val aliases = StoryArcAliases.of(listOf(UserStoryArc(UserStoryArcId("ap"), "Absolute Power", catalogId = absolutePowerStoryArc.id, alias = "Zeta")))

        // When
        val byAlias = entries.sortedWith(spec(ComicBookCollectionSortField.EVENT_ALIAS to true).comparator(aliases)!!).map { it.id.value }
        val byAliasDescending = entries.sortedWith(spec(ComicBookCollectionSortField.EVENT_ALIAS to false).comparator(aliases)!!).map { it.id.value }

        // Then: comics in no arc last either way, and the catalog's names still sort as they are
        assertEquals(listOf("e1", "e3", "e2"), byAlias)
        assertEquals(listOf("e3", "e1", "e2"), byAliasDescending)
        assertEquals(listOf("e3", "e1", "e2"), entries.sortedBy(spec(ComicBookCollectionSortField.EVENT to true)))
    }

    @Test
    fun testTitleAliasSortsByTheAliasElseTheTitle() {
        // Given: X-Men aliased to file before Batman; Absolute Batman without one goes by its own title
        val entries = listOf(
            comicBookCollectionEntry(comicBook(1, batmanComicBookSeries, "1"), addedAtMillis = 1),
            comicBookCollectionEntry(comicBook(2, xMenComicBookSeries, "1"), addedAtMillis = 2).copy(alias = ComicBookAlias(title = "aardvark")),
            comicBookCollectionEntry(comicBook(3, absoluteBatmanComicBookSeries, "1"), addedAtMillis = 3),
            comicBookCollectionEntry(null, addedAtMillis = 4),
        )

        // When / Then: case doesn't matter, unresolved scans last both ways, and Title still ignores the alias
        assertEquals(listOf("e2", "e3", "e1", "e4"), entries.sortedBy(spec(ComicBookCollectionSortField.TITLE_ALIAS to true)))
        assertEquals(listOf("e1", "e3", "e2", "e4"), entries.sortedBy(spec(ComicBookCollectionSortField.TITLE_ALIAS to false)))
        assertEquals(listOf("e3", "e1", "e2", "e4"), entries.sortedBy(spec(ComicBookCollectionSortField.TITLE to true)))
    }

    @Test
    fun testIssueNumberAliasSortsByTheAliasElseTheNumber() {
        // Given: a Rebirth one-shot filed as #0.5, ahead of #1, the way a longbox files numbers
        val entries = listOf(
            comicBookCollectionEntry(comicBook(1, batmanComicBookSeries, "2"), addedAtMillis = 1),
            comicBookCollectionEntry(comicBook(2, batmanComicBookSeries, "1"), addedAtMillis = 2),
            comicBookCollectionEntry(comicBook(3, batmanComicBookSeries, "1"), addedAtMillis = 3).copy(alias = ComicBookAlias(issueNumber = "0.5")),
            comicBookCollectionEntry(null, addedAtMillis = 4),
        )

        // When / Then
        assertEquals(listOf("e3", "e2", "e1", "e4"), entries.sortedBy(spec(ComicBookCollectionSortField.ISSUE_NUMBER_ALIAS to true)))
        assertEquals(listOf("e2", "e3", "e1", "e4"), entries.sortedBy(spec(ComicBookCollectionSortField.ISSUE_NUMBER to true)))
    }

    @Test
    fun testTitleAliasThenIssueNumberAliasFilesAnIssueInAnotherSeries() {
        // Given: Absolute Batman #1 aliased into the Batman run as #0
        val entries = listOf(
            comicBookCollectionEntry(comicBook(1, batmanComicBookSeries, "1"), addedAtMillis = 1),
            comicBookCollectionEntry(comicBook(2, absoluteBatmanComicBookSeries, "1"), addedAtMillis = 2).copy(alias = ComicBookAlias("Batman", "0")),
            comicBookCollectionEntry(comicBook(3, xMenComicBookSeries, "1"), addedAtMillis = 3),
        )

        // When
        val sorted = entries.sortedBy(spec(ComicBookCollectionSortField.TITLE_ALIAS to true, ComicBookCollectionSortField.ISSUE_NUMBER_ALIAS to true))

        // Then
        assertEquals(listOf("e2", "e1", "e3"), sorted)
    }

    @Test
    fun testEventSortsByFirstStoryArc() {
        // Given
        val entries = listOf(
            comicBookCollectionEntry(comicBook(1, batmanComicBookSeries, "1"), addedAtMillis = 1),
            comicBookCollectionEntry(comicBook(2, batmanComicBookSeries, "2", arcs = listOf(absolutePowerStoryArc)), addedAtMillis = 2),
        )

        // When / Then: books in an event first, then the rest
        assertEquals(listOf("e2", "e1"), entries.sortedBy(spec(ComicBookCollectionSortField.EVENT to true)))
    }

    @Test
    fun testPublisherSortsByName() {
        // Given
        val entries = listOf(
            comicBookCollectionEntry(comicBook(1, xMenComicBookSeries, "1", publisher = marvelComicBookPublisher), addedAtMillis = 1),
            comicBookCollectionEntry(comicBook(2, batmanComicBookSeries, "1"), addedAtMillis = 2),
        )

        // When / Then: DC before Marvel
        assertEquals(listOf("e2", "e1"), entries.sortedBy(spec(ComicBookCollectionSortField.PUBLISHER to true)))
    }

    @Test
    fun testCoverSortsByCoverName() {
        // Given
        val entries = listOf(
            comicBookCollectionEntry(comicBook(1, batmanComicBookSeries, "1").let { it.copy(coverA = it.coverA.copy(name = "Cover B")) }, addedAtMillis = 1),
            comicBookCollectionEntry(comicBook(2, batmanComicBookSeries, "1"), addedAtMillis = 2),
        )

        // When / Then
        assertEquals(listOf("e2", "e1"), entries.sortedBy(spec(ComicBookCollectionSortField.COVER to true)))
    }

    @Test
    fun testReleaseDateSortsByStoreDate() {
        // Given
        val entries = listOf(
            comicBookCollectionEntry(comicBook(1, batmanComicBookSeries, "2", storeDate = CalendarDate(2024, 11, 13)), addedAtMillis = 1),
            comicBookCollectionEntry(comicBook(2, batmanComicBookSeries, "1", storeDate = CalendarDate(2024, 10, 9)), addedAtMillis = 2),
            comicBookCollectionEntry(comicBook(3, batmanComicBookSeries, "3"), addedAtMillis = 3),
        )

        // When / Then: oldest first, undated last
        assertEquals(listOf("e2", "e1", "e3"), entries.sortedBy(spec(ComicBookCollectionSortField.RELEASE_DATE to true)))
    }

    @Test
    fun testCoverDateSortsByCoverDate() {
        // Given: cover dates run months ahead of release, and can disagree with them
        val entries = listOf(
            comicBookCollectionEntry(comicBook(1, batmanComicBookSeries, "1").copy(coverDate = CalendarDate(2025, 1, 1)), addedAtMillis = 1),
            comicBookCollectionEntry(comicBook(2, batmanComicBookSeries, "2").copy(coverDate = CalendarDate(2024, 12, 1)), addedAtMillis = 2),
        )

        // When / Then
        assertEquals(listOf("e2", "e1"), entries.sortedBy(spec(ComicBookCollectionSortField.COVER_DATE to true)))
    }

    @Test
    fun testUpToThreeDifferentFieldsIsValid() {
        // Given
        val fields = listOf(ComicBookCollectionSortField.TITLE, ComicBookCollectionSortField.ISSUE_NUMBER, ComicBookCollectionSortField.WRITER)

        // Then
        assertTrue(ComicBookCollectionSortSpec().isValid)
        assertTrue(ComicBookCollectionSortSpec(fields.map { ComicBookCollectionSortLevel(it) }).isValid)
    }

    @Test
    fun testMoreThanThreeLevelsIsNotValid() {
        // Given
        val fields = listOf(
            ComicBookCollectionSortField.TITLE,
            ComicBookCollectionSortField.ISSUE_NUMBER,
            ComicBookCollectionSortField.WRITER,
            ComicBookCollectionSortField.ARTIST,
        )

        // Then
        assertFalse(ComicBookCollectionSortSpec(fields.map { ComicBookCollectionSortLevel(it) }).isValid)
    }

    @Test
    fun testTheSameFieldTwiceIsNotValid() {
        // Given
        val levels = listOf(
            ComicBookCollectionSortLevel(ComicBookCollectionSortField.TITLE),
            ComicBookCollectionSortLevel(ComicBookCollectionSortField.TITLE, false),
        )

        // Then
        assertFalse(ComicBookCollectionSortSpec(levels).isValid)
    }

    @Test
    fun testComicsWithNothingToSortByStayLastWhicheverWayEveryFieldSorts() {
        // Given: a comic with every detail, one the catalog knows little about, and two scans it hasn't matched
        val full = comicBook(
            1,
            batmanComicBookSeries,
            "1",
            credits = listOf(writer(kingComicBookCreator), penciller(janinComicBookCreator)),
            arcs = listOf(absolutePowerStoryArc),
            storeDate = CalendarDate(2024, 10, 9),
        ).copy(coverDate = CalendarDate(2024, 12, 1))
        val entries = listOf(
            comicBookCollectionEntry(null, addedAtMillis = 1),
            comicBookCollectionEntry(null, addedAtMillis = 2),
            comicBookCollectionEntry(comicBook(3, batmanComicBookSeries, "1"), addedAtMillis = 3),
            comicBookCollectionEntry(full, addedAtMillis = 4),
        )
        val everyComicHas = setOf(
            ComicBookCollectionSortField.TITLE,
            ComicBookCollectionSortField.TITLE_ALIAS,
            ComicBookCollectionSortField.ISSUE_NUMBER,
            ComicBookCollectionSortField.ISSUE_NUMBER_ALIAS,
            ComicBookCollectionSortField.PUBLISHER,
            ComicBookCollectionSortField.COVER,
        )

        for (field in ComicBookCollectionSortField.entries) {
            for (ascending in listOf(true, false)) {
                // When
                val sorted = entries.sortedBy(spec(field to ascending))

                // Then: ties keep the order they were in
                assertEquals(if (field in everyComicHas) listOf("e3", "e4", "e1", "e2") else listOf("e4", "e1", "e2", "e3"), sorted, "$field $ascending")
            }
        }
    }

    @Test
    fun testComicsWithoutTheValueSortLastWhicheverFieldItIs() {
        // Given: a scan nothing is known about, a comic with no credits or arcs, and one with everything
        val full =
            comicBook(
                3,
                xMenComicBookSeries,
                "1",
                credits = listOf(writer(kingComicBookCreator), penciller(janinComicBookCreator)),
                arcs = listOf(absolutePowerStoryArc),
            )
        val entries = listOf(
            comicBookCollectionEntry(null, addedAtMillis = 1),
            comicBookCollectionEntry(comicBook(2, absoluteBatmanComicBookSeries, "1"), addedAtMillis = 2),
            comicBookCollectionEntry(full, addedAtMillis = 3),
        )

        // When / Then
        listOf(ComicBookCollectionSortField.WRITER, ComicBookCollectionSortField.ARTIST, ComicBookCollectionSortField.EVENT).forEach { field ->
            listOf(true, false).forEach { ascending -> assertEquals("e3", entries.sortedBy(spec(field to ascending)).first(), "$field $ascending") }
        }
        listOf(ComicBookCollectionSortField.PUBLISHER, ComicBookCollectionSortField.COVER).forEach { field ->
            assertEquals("e1", entries.sortedBy(spec(field to true)).last(), "$field")
        }
    }
}
