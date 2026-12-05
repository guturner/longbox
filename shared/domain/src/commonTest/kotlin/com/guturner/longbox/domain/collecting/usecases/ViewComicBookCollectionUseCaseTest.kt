package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.Fixtures.absoluteBatmanComicBookSeries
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
import com.guturner.longbox.domain.MockComicBookCollectionRepository
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionQuery
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionQueryFilter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ViewComicBookCollectionUseCaseTest {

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

    // entries with container assignments
    private val inContainer1 = batman10.copy(containerId = container1, containerName = "Box A")
    private val inContainer2 = absolute1.copy(containerId = container2, containerName = "Box B")

    // FIX-39: when containerIds filter is set, facets should come from that container's
    // entries only, not the whole collection.
    @Test
    fun testViewComicBookCollectionUseCaseScopesFacetsToContainerWhenFilterActive() = runTest {
        // Given
        val entriesWithContainers = listOf(inContainer1, inContainer2, batman2)
        val mockComicBookCollectionRepository = MockComicBookCollectionRepository(entriesWithContainers)
        val mockViewComicBookCollectionUseCase = ViewComicBookCollectionUseCase(mockComicBookCollectionRepository)

        // When
        val view = mockViewComicBookCollectionUseCase(
            flowOf(
                ComicBookCollectionQuery(
                    filter = ComicBookCollectionQueryFilter(containerIds = setOf(container1)),
                ),
            ),
        ).first()

        // Then
        assertEquals(1, view.entries.size) // Only inContainer1 (batman10 by King) is in container1
        assertEquals(listOf("Tom King"), view.facets.writers.map { it.label })
    }

    @Test
    fun testViewComicBookCollectionUseCaseBuildsFacetsFromWholeCollectionWithNoContainerFilter() = runTest {
        // Given
        val entries = listOf(batman10, batman2, absolute1, xMen1)
        val mockComicBookCollectionRepository = MockComicBookCollectionRepository(entries)
        val mockViewComicBookCollectionUseCase = ViewComicBookCollectionUseCase(mockComicBookCollectionRepository)

        // When
        val view = mockViewComicBookCollectionUseCase(
            flowOf(
                ComicBookCollectionQuery(
                    filter = ComicBookCollectionQueryFilter(writerIds = setOf(kingComicBookCreator.id)),
                ),
            ),
        ).first()

        // Then
        assertEquals(2, view.entries.size)
        val writerLabels = view.facets.writers.map { it.label } // Filtered to King's issues only, but facets span all entries
        assertTrue(writerLabels.contains("Tom King"))
        assertTrue(writerLabels.contains("Scott Snyder"))
    }
}
