package com.guturner.longbox.domain.sorting.entities

import com.guturner.longbox.domain.Fixtures.absoluteBatmanComicBookSeries
import com.guturner.longbox.domain.Fixtures.absolutePowerStoryArc
import com.guturner.longbox.domain.Fixtures.batmanComicBookSeries
import com.guturner.longbox.domain.Fixtures.comicBook
import com.guturner.longbox.domain.Fixtures.comicBookCollectionEntry
import com.guturner.longbox.domain.Fixtures.janinComicBookCreator
import com.guturner.longbox.domain.Fixtures.kingComicBookCreator
import com.guturner.longbox.domain.Fixtures.marvelComicBookPublisher
import com.guturner.longbox.domain.Fixtures.penciller
import com.guturner.longbox.domain.Fixtures.snyderComicBookCreator
import com.guturner.longbox.domain.Fixtures.writer
import com.guturner.longbox.domain.Fixtures.xMenComicBookSeries
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.CharacterRef
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.CharacterId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSort
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ComicBookCollectionQueryFilterTest {

    private val container1 = ContainerId("00000000-0000-0000-0000-000000000001")
    private val container2 = ContainerId("00000000-0000-0000-0000-000000000002")

    private val batman10 = comicBookCollectionEntry(
        comicBook(1, batmanComicBookSeries, "10", credits = listOf(writer(kingComicBookCreator), penciller(janinComicBookCreator))),
        addedAtMillis = 1,
    )
    private val batman2 = comicBookCollectionEntry(
        comicBook(2, batmanComicBookSeries, "2", credits = listOf(writer(kingComicBookCreator))),
        addedAtMillis = 2,
    )
    private val absolute1 = comicBookCollectionEntry(
        comicBook(3, absoluteBatmanComicBookSeries, "1", credits = listOf(writer(snyderComicBookCreator))),
        addedAtMillis = 3,
    )
    private val xMen1 = comicBookCollectionEntry(comicBook(4, xMenComicBookSeries, "1", publisher = marvelComicBookPublisher), addedAtMillis = 4)
    private val pending = comicBookCollectionEntry(null, addedAtMillis = 5, state = ComicBookCollectionEntryLifecycleState.PENDING)

    // entries with container assignments
    private val inContainer1 = batman10.copy(containerId = container1, containerName = "Box A")
    private val inContainer2 = absolute1.copy(containerId = container2, containerName = "Box B")

    @Test
    fun testIsEmptyFilterIsEmpty() {
        assertTrue(ComicBookCollectionQueryFilter().isEmpty)
    }

    @Test
    fun testIsEmptyFilterWithTextIsNotEmpty() {
        assertFalse(ComicBookCollectionQueryFilter(text = "batman").isEmpty)
    }

    @Test
    fun testIsEmptyFilterWithContainerIsNotEmpty() {
        assertFalse(ComicBookCollectionQueryFilter(containerIds = setOf(container1)).isEmpty)
    }

    @Test
    fun testContainerFilterMatchesExactId() {
        // Given
        val filter = ComicBookCollectionQueryFilter(containerIds = setOf(container1))

        // Then
        assertTrue(filter.matches(inContainer1))
        assertFalse(filter.matches(inContainer2))
        assertFalse(filter.matches(batman2)) // no container
    }

    @Test
    fun testContainerFilterExcludesNullContainerId() {
        // Given
        val filter = ComicBookCollectionQueryFilter(containerIds = setOf(container1))

        // Then
        assertFalse(filter.matches(batman10)) // batman10 has no containerId
    }

    @Test
    fun testContainerFilterOrAcrossMultipleContainers() {
        // Given
        val filter = ComicBookCollectionQueryFilter(containerIds = setOf(container1, container2))

        // Then
        assertTrue(filter.matches(inContainer1))
        assertTrue(filter.matches(inContainer2))
        assertFalse(filter.matches(batman2))
    }

    @Test
    fun testPendingEntryWithNoContainerExcludedByContainerFilter() {
        // Given
        val filter = ComicBookCollectionQueryFilter(containerIds = setOf(container1))

        // Then
        assertFalse(filter.matches(pending))
    }

    @Test
    fun testContainerAndSeriesFilterIsAnd() {
        // Given

        // inContainer1 is batman series in container1 — should match both
        val filter = ComicBookCollectionQueryFilter(
            containerIds = setOf(container1),
            writerIds = setOf(kingComicBookCreator.id),
        )

        // Then
        assertTrue(filter.matches(inContainer1))
        assertFalse(filter.matches(batman2)) // right writer but wrong container
    }

    @Test
    fun testPendingEntryMatchedByScannedCode() {
        // Given
        val scannedPending = pending.copy(scannedBarcode = "759606095582")

        // Then
        assertTrue(ComicBookCollectionQueryFilter(text = "759606095582").matches(scannedPending))
        assertFalse(ComicBookCollectionQueryFilter(text = "000000000000").matches(scannedPending))
    }

    @Test
    fun testPendingEntryWithEmptyFilterMatches() {
        assertTrue(ComicBookCollectionQueryFilter().matches(pending))
    }

    @Test
    fun testPendingEntryWithNonTextFilterDoesNotMatch() {
        // A pending entry with no comic cannot match series/publisher/writer filters
        assertFalse(ComicBookCollectionQueryFilter(writerIds = setOf(kingComicBookCreator.id)).matches(pending))
    }

    @Test
    fun testFilterBySeriesId() {
        // Given
        val filter = ComicBookCollectionQueryFilter(seriesIds = setOf(batmanComicBookSeries.id))

        // Then
        assertTrue(filter.matches(batman10))
        assertTrue(filter.matches(batman2))
        assertFalse(filter.matches(absolute1))
        assertFalse(filter.matches(xMen1))
    }

    @Test
    fun testFilterByPublisherId() {
        // Given
        val filter = ComicBookCollectionQueryFilter(publisherIds = setOf(marvelComicBookPublisher.id))

        // Then
        assertTrue(filter.matches(xMen1))
        assertFalse(filter.matches(batman10))
    }

    @Test
    fun testFilterByStoryArc() {
        // Given
        val withArc = comicBookCollectionEntry(comicBook(10, batmanComicBookSeries, "5", arcs = listOf(absolutePowerStoryArc)), addedAtMillis = 10)
        val filter = ComicBookCollectionQueryFilter(storyArcs = setOf(StoryArcKey.Catalog(absolutePowerStoryArc.id)))

        // Then
        assertTrue(filter.matches(withArc))
        assertFalse(filter.matches(batman10))
    }

    @Test
    fun testFacetsFromAllEntriesIncludeAllWriters() {
        // Given
        val entries = listOf(batman10, batman2, absolute1, xMen1)
        val facets = ComicBookCollectionFacets.from(entries)
        val writerLabels = facets.writers.map { it.label }

        // Then
        assertTrue(writerLabels.contains("Tom King"))
        assertTrue(writerLabels.contains("Scott Snyder"))
    }

    @Test
    fun testFacetCountsReflectOccurrences() {
        // Given

        // king writes 2 batman issues, snyder writes 1
        val entries = listOf(batman10, batman2, absolute1)
        val facets = ComicBookCollectionFacets.from(entries)
        val kingFacet = facets.writers.first { it.label == "Tom King" }
        val snyderFacet = facets.writers.first { it.label == "Scott Snyder" }

        // Then
        assertEquals(2, kingFacet.count)
        assertEquals(1, snyderFacet.count)
    }

    @Test
    fun testFacetsSortedByCountDescThenLabel() {
        // Given
        val entries = listOf(batman10, batman2, absolute1)
        val facets = ComicBookCollectionFacets.from(entries)

        // Then

        // King(2) should appear before Snyder(1)
        assertEquals("Tom King", facets.writers.first().label)
    }

    @Test
    fun testFacetsEmptyForEmptyList() {
        // Given
        val facets = ComicBookCollectionFacets.from(emptyList())

        // Then
        assertTrue(facets.writers.isEmpty())
        assertTrue(facets.series.isEmpty())
    }

    @Test
    fun testRecentlyAddedSortNewestFirst() {
        // Given
        val entries = listOf(batman10, batman2, absolute1) // added 1,2,3

        // When
        val sorted = entries.sortedWith(ComicBookCollectionSort.RECENTLY_ADDED.comparator)

        // Then
        assertEquals(listOf(3L, 2L, 1L), sorted.map { it.addedAtEpochMillis })
    }

    @Test
    fun testReleaseDateSortNewestFirst() {
        // Given
        val dated1 = comicBookCollectionEntry(comicBook(1, batmanComicBookSeries, "1", storeDate = CalendarDate(2024, 1, 1)), addedAtMillis = 1)
        val dated2 = comicBookCollectionEntry(comicBook(2, batmanComicBookSeries, "2", storeDate = CalendarDate(2024, 6, 1)), addedAtMillis = 2)
        val undated = comicBookCollectionEntry(comicBook(3, batmanComicBookSeries, "3"), addedAtMillis = 3)

        // When
        val sorted = listOf(undated, dated1, dated2).sortedWith(ComicBookCollectionSort.RELEASE_DATE_NEWEST.comparator)

        // Then
        assertEquals(listOf(2L, 1L, 3L), sorted.map { it.addedAtEpochMillis })
    }

    @Test
    fun testSeriesThenIssueSortGroupsBySeries() {
        // Given
        val e1 = comicBookCollectionEntry(comicBook(1, batmanComicBookSeries, "1"), addedAtMillis = 1)
        val e2 = comicBookCollectionEntry(comicBook(2, xMenComicBookSeries, "1", publisher = marvelComicBookPublisher), addedAtMillis = 2)
        val e3 = comicBookCollectionEntry(comicBook(3, batmanComicBookSeries, "2"), addedAtMillis = 3)

        // When
        val sorted = listOf(e2, e3, e1).sortedWith(ComicBookCollectionSort.SERIES_THEN_ISSUE.comparator)

        // Then
        assertEquals(listOf(1L, 3L, 2L), sorted.map { it.addedAtEpochMillis })
    }

    private val batman = CharacterRef(CharacterId(1), "Batman")
    private val robin = CharacterRef(CharacterId(2), "Robin")
    private val comicVineBatman = CharacterRef(CharacterId(1, IntegrationId.COMICVINE), "Batman")

    private fun withCast(
        entry: ComicBookCollectionEntry,
        vararg cast: CharacterRef,
    ) = entry.copy(comicBook = entry.comicBook!!.copy(characters = cast.toList()))

    @Test
    fun testCharacterFilterMatchesAnyChosenCharacter() {
        // Given (FEAT-49)
        val entries = listOf(withCast(batman10, batman, robin), withCast(batman2, robin), withCast(absolute1, batman), xMen1)

        // When
        val filter = ComicBookCollectionQueryFilter(characters = setOf(batman.id))

        // Then
        assertEquals(listOf(1L, 3L), entries.filter(filter::matches).map { it.comicBook!!.id.value })
        assertFalse(filter.isEmpty)
    }

    @Test
    fun testCharacterIdsFromAnotherCatalogDontMatch() {
        // Given: Metron's Batman and ComicVine's share a number, but not a catalog
        val filter = ComicBookCollectionQueryFilter(characters = setOf(comicVineBatman.id))

        // Then
        assertFalse(filter.matches(withCast(batman10, batman)))
        assertTrue(filter.matches(withCast(batman2, comicVineBatman)))
    }

    @Test
    fun testACharacterFilterSkipsComicsNotLookedUpYet() {
        // Given: cached before FEAT-49, so no cast yet
        val notYet = batman10.copy(comicBook = batman10.comicBook!!.copy(characters = null))

        // Then
        assertFalse(ComicBookCollectionQueryFilter(characters = setOf(batman.id)).matches(notYet))
    }

    @Test
    fun testTextSearchFindsCharacters() {
        // Then
        assertTrue(ComicBookCollectionQueryFilter(text = "rob").matches(withCast(xMen1, robin)))
        assertFalse(ComicBookCollectionQueryFilter(text = "rob").matches(xMen1))
    }

    @Test
    fun testCharacterFacetsCountEachComicOnce() {
        // Given: Batman twice on one comic's list, as a catalog might send him
        val entries = listOf(withCast(batman10, batman, batman, robin), withCast(absolute1, batman), withCast(batman2, robin), xMen1)

        // When
        val facets = ComicBookCollectionFacets.from(entries)

        // Then: most used first, then A to Z
        assertEquals(listOf(Facet(batman.id, "Batman", 2), Facet(robin.id, "Robin", 2)), facets.characters)
        assertTrue(ComicBookCollectionFacets.EMPTY.characters.isEmpty())
    }
}
