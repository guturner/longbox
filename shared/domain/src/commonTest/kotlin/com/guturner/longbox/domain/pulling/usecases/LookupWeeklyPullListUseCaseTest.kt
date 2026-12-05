package com.guturner.longbox.domain.pulling.usecases

import com.guturner.longbox.domain.Fixtures
import com.guturner.longbox.domain.collecting.entities.CalendarDate
import com.guturner.longbox.domain.collecting.entities.Clock
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogRepository
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.crediting.entities.ComicBookCreator
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.pulling.constants.DEFAULT_PULL_LIST_PUBLISHERS
import com.guturner.longbox.domain.pulling.entities.ComicBookReleaseWeek
import com.guturner.longbox.domain.sorting.entities.StoryArc
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LookupWeeklyPullListUseCaseTest {

    private val dynamite = ComicBookPublisher(PublisherId(3), "Dynamite Entertainment")
    private val image = ComicBookPublisher(PublisherId(4), "Image Comics")

    private val dcComic = Fixtures.comicBook(1, Fixtures.batmanComicBookSeries, "1")
    private val marvelComic = Fixtures.comicBook(2, Fixtures.xMenComicBookSeries, "1", publisher = Fixtures.marvelComicBookPublisher)
    private val dynamiteComic = Fixtures.comicBook(3, Fixtures.batmanComicBookSeries, "1", publisher = dynamite)
    private val imageComic = Fixtures.comicBook(4, Fixtures.batmanComicBookSeries, "1", publisher = image)

    private val week = ComicBookReleaseWeek.containing(CalendarDate(2024, 10, 2))

    private val requestedPublishers = mutableListOf<Set<String>>()

    private fun mockComicBookCatalogRepository(comics: List<ComicBook>): ComicBookCatalogRepository = object : ComicBookCatalogRepository {
        override suspend fun findComicBookReleasesInRange(
            from: CalendarDate,
            to: CalendarDate,
            publisherNames: Set<String>,
        ): Result<List<ComicBook>> {
            requestedPublishers += publisherNames
            return Result.Success(comics)
        }
        override suspend fun findComicBookById(id: ComicBookId) = Result.Success(comics.first { it.id == id })
        override suspend fun findComicBookCreatorById(id: ComicBookCreatorId): Result<ComicBookCreator> = error("not needed")
        override suspend fun findStoryArcById(id: StoryArcId): Result<StoryArc> = error("not needed")
    }

    private val clock = Clock { CalendarDate(2024, 10, 2) }

    @Test
    fun testDefaultFilterOnlyShowsFollowedPublishers() = runTest {
        // Given
        val mockLookupWeeklyPullListUseCase = LookupWeeklyPullListUseCase(
            mockComicBookCatalogRepository(listOf(dcComic, marvelComic, dynamiteComic, imageComic)),
            clock,
        )

        // When
        val result = mockLookupWeeklyPullListUseCase(week)
        assertTrue(result is Result.Success)
        val names = result.value.map { it.publisher.name }.toSet()

        // Then
        assertTrue(names.all { it in DEFAULT_PULL_LIST_PUBLISHERS }, "Got unexpected publisher: $names")
        assertTrue("DC Comics" in names)
        assertTrue("Marvel" in names)
        assertTrue("Dynamite Entertainment" in names)
        assertTrue("Image Comics" !in names)
    }

    @Test
    fun testRequestedPublishersArePassedToTheCatalog() = runTest {
        // Given
        val mockLookupWeeklyPullListUseCase = LookupWeeklyPullListUseCase(
            mockComicBookCatalogRepository(listOf(dcComic, imageComic)),
            clock,
        )

        // When
        val result = mockLookupWeeklyPullListUseCase(week, publishers = setOf("Image Comics"))

        // Then
        assertEquals(listOf(setOf("Image Comics")), requestedPublishers)
        assertTrue(result is Result.Success)
        assertEquals(listOf(imageComic.id), result.value.map { it.id })
    }

    @Test
    fun testEmptyPublishersSetReturnsAll() = runTest {
        // Given
        val mockLookupWeeklyPullListUseCase = LookupWeeklyPullListUseCase(
            mockComicBookCatalogRepository(listOf(dcComic, marvelComic, imageComic)),
            clock,
        )

        // When
        val result = mockLookupWeeklyPullListUseCase(week, publishers = emptySet())

        // Then
        assertTrue(result is Result.Success)
        assertEquals(3, result.value.size)
    }

    @Test
    fun testSpecificPublisherFilterReturnsOnlyThatPublisher() = runTest {
        // Given
        val mockLookupWeeklyPullListUseCase = LookupWeeklyPullListUseCase(
            mockComicBookCatalogRepository(listOf(dcComic, marvelComic, dynamiteComic)),
            clock,
        )

        // When
        val result = mockLookupWeeklyPullListUseCase(week, publishers = setOf("DC Comics"))

        // Then
        assertTrue(result is Result.Success)
        assertEquals(1, result.value.size)
        assertEquals("DC Comics", result.value.first().publisher.name)
    }

    @Test
    fun testResultsAreSortedByPublisherThenSeriesThenIssue() = runTest {
        // Given
        val batman1 = Fixtures.comicBook(10, Fixtures.batmanComicBookSeries, "1")
        val batman2 = Fixtures.comicBook(11, Fixtures.batmanComicBookSeries, "2")
        val absoluteBatman1 = Fixtures.comicBook(12, Fixtures.absoluteBatmanComicBookSeries, "1")

        val mockLookupWeeklyPullListUseCase = LookupWeeklyPullListUseCase(
            mockComicBookCatalogRepository(listOf(batman2, absoluteBatman1, batman1)),
            clock,
        )

        // When
        val result = mockLookupWeeklyPullListUseCase(week, publishers = setOf("DC Comics"))

        // Then
        assertTrue(result is Result.Success)
        // "Absolute Batman" sorts before "Batman"
        assertEquals(listOf(ComicBookId(12), ComicBookId(10), ComicBookId(11)), result.value.map { it.id })
    }

    @Test
    fun testReleaseWeekContainingWednesdayCoversWholeWeek() {
        // Given
        val wednesday = CalendarDate(2024, 10, 2)

        // When
        val result = ComicBookReleaseWeek.containing(wednesday)

        // Then
        assertEquals(CalendarDate(2024, 9, 29), result.start) // Sunday
        assertEquals(CalendarDate(2024, 10, 5), result.end) // Saturday
        assertEquals(wednesday, result.wednesday)
    }

    @Test
    fun testReleaseWeekNavigationPreviousAndNext() {
        // Oct 2, 2024 = Wednesday → week is Sep 29 – Oct 5
        val w = ComicBookReleaseWeek.containing(CalendarDate(2024, 10, 2))

        // previous: containing(Sep 28 = Saturday) → Sep 22 – Sep 28
        val prev = w.previous()
        assertEquals(CalendarDate(2024, 9, 22), prev.start)
        assertEquals(CalendarDate(2024, 9, 28), prev.end)

        // next: containing(Oct 6 = Sunday) → Oct 6 – Oct 12
        val next = w.next()
        assertEquals(CalendarDate(2024, 10, 6), next.start)
        assertEquals(CalendarDate(2024, 10, 12), next.end)
    }
}
