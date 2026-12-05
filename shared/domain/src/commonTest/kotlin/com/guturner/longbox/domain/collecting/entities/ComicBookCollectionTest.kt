package com.guturner.longbox.domain.collecting.entities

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
import com.guturner.longbox.domain.MockComicBookCollectionRepository
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.usecases.ViewComicBookCollectionUseCase
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSort
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionQuery
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionQueryFilter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class ComicBookCollectionTest {

    private val batman10 = comicBookCollectionEntry(
        comicBook(
            1,
            batmanComicBookSeries,
            "10",
            credits = listOf(
                writer(kingComicBookCreator),
                penciller(janinComicBookCreator),
            ),
        ),
        addedAtMillis = 1,
    )

    private val batman2 = comicBookCollectionEntry(
        comicBook(
            2,
            batmanComicBookSeries,
            "2",
            credits = listOf(
                writer(kingComicBookCreator),
                penciller(janinComicBookCreator),
            ),
            arcs = listOf(absolutePowerStoryArc),
        ),
        addedAtMillis = 2,
    )

    private val absolute1 = comicBookCollectionEntry(
        comicBook(
            3,
            absoluteBatmanComicBookSeries,
            "1",
            storeDate = CalendarDate(2024, 10, 9),
            credits = listOf(
                writer(snyderComicBookCreator),
                penciller(dragottaComicBookCreator),
            ),
        ),
        addedAtMillis = 3,
    )

    private val xMen1 = comicBookCollectionEntry(
        comicBook(
            4,
            xMenComicBookSeries,
            "1",
            publisher = marvelComicBookPublisher,
            storeDate = CalendarDate(2024, 7, 10),
        ),
        addedAtMillis = 4,
    )

    private val pending = comicBookCollectionEntry(
        null,
        addedAtMillis = 5,
        state = ComicBookCollectionEntryLifecycleState.PENDING,
    )

    private val allComicBookCollectionEntries = listOf(xMen1, batman10, pending, absolute1, batman2)

    private fun query(
        filter: ComicBookCollectionQueryFilter = ComicBookCollectionQueryFilter(),
        sort: ComicBookCollectionSort = ComicBookCollectionSort.SERIES_THEN_ISSUE,
    ) = allComicBookCollectionEntries.filter(filter::matches).sortedWith(sort.comparator).map { it.id.value }

    @Test
    fun testDefaultSortIsSeriesThenIssueWithPendingLast() {
        assertEquals(listOf("e3", "e2", "e1", "e4", "e5"), query())
    }

    @Test
    fun testFilterByWriter() {
        assertEquals(listOf("e2", "e1"), query(ComicBookCollectionQueryFilter(writerIds = setOf(kingComicBookCreator.id))))
    }

    @Test
    fun testFilterByArtistMatchesPencillers() {
        assertEquals(listOf("e3"), query(ComicBookCollectionQueryFilter(artistIds = setOf(dragottaComicBookCreator.id))))
    }

    @Test
    fun testFilterByEventAndWriterIsAnd() {
        // Given
        val filter = ComicBookCollectionQueryFilter(
            writerIds = setOf(kingComicBookCreator.id, snyderComicBookCreator.id),
            storyArcIds = setOf(absolutePowerStoryArc.id),
        )

        // Then
        assertEquals(listOf("e2"), query(filter))
    }

    @Test
    fun testTextSearchCoversCreatorsAndEvents() {
        assertEquals(listOf("e2"), query(ComicBookCollectionQueryFilter(text = "absolute power")))
        assertEquals(listOf("e3"), query(ComicBookCollectionQueryFilter(text = "dragotta")))
    }

    @Test
    fun testReleaseDateSortPutsUndatedLast() {
        assertEquals(listOf("e3", "e4"), query(sort = ComicBookCollectionSort.RELEASE_DATE_NEWEST).take(2))
    }

    @Test
    fun testViewComicBookCollectionUseCaseBuildsFacetsFromWholeCollection() = runTest {
        // Given
        val mockMockComicBookCollectionRepository = MockComicBookCollectionRepository(allComicBookCollectionEntries)
        val mockViewComicBookCollectionUseCase = ViewComicBookCollectionUseCase(mockMockComicBookCollectionRepository)

        // When
        val view = mockViewComicBookCollectionUseCase(
            flowOf(
                ComicBookCollectionQuery(ComicBookCollectionQueryFilter(publisherIds = setOf(marvelComicBookPublisher.id))),
            ),
        ).first()

        // Then
        assertEquals(1, view.entries.size)
        assertEquals(5, view.totalInCollection)
        assertEquals(listOf("Tom King", "Scott Snyder"), view.facets.writers.map { it.label })
        assertEquals(2, view.facets.writers.first().count)
        assertEquals(listOf("Absolute Power"), view.facets.storyArcs.map { it.label })
    }
}
