package com.guturner.longbox.domain.pulling.usecases

import com.guturner.longbox.domain.Fixtures
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogRepository
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.crediting.entities.ComicBookCreator
import com.guturner.longbox.domain.pulling.entities.ComicBookReleaseWeek
import com.guturner.longbox.domain.pulling.entities.WeeklyReleases
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StreamWeeklyReleasesUseCaseTest {

    private val dcComic = Fixtures.comicBook(1, Fixtures.batmanComicBookSeries, "1")
    private val marvelComic = Fixtures.comicBook(2, Fixtures.xMenComicBookSeries, "1", publisher = Fixtures.marvelComicBookPublisher)

    private val week = ComicBookReleaseWeek.containing(CalendarDate(2024, 10, 2))

    /** One publisher per request: answers with that publisher's books, or the error or gate set for it. */
    private inner class PerPublisherCatalog(private val comics: List<ComicBook>) : ComicBookCatalogRepository {
        val requests = mutableListOf<Set<String>>()
        val errors = mutableMapOf<String, ApplicationError>()
        val gates = mutableMapOf<String, CompletableDeferred<Unit>>()
        var inFlight = 0
        var maxInFlight = 0

        override suspend fun findComicBookReleasesInRange(
            from: CalendarDate,
            to: CalendarDate,
            publisherNames: Set<String>,
        ): Result<List<ComicBook>> {
            requests += publisherNames
            inFlight++
            maxInFlight = maxOf(maxInFlight, inFlight)
            try {
                publisherNames.forEach { gates[it]?.await() }
                publisherNames.firstNotNullOfOrNull { errors[it] }?.let { return Result.Failure(it) }
                return Result.Success(comics.filter { it.publisher.name in publisherNames })
            } finally {
                inFlight--
            }
        }
        override suspend fun findComicBookById(id: ComicBookId): Result<ComicBook> = error("not needed")
        override suspend fun findComicBookCreatorById(id: ComicBookCreatorId): Result<ComicBookCreator> = error("not needed")
        override suspend fun findStoryArcById(id: StoryArcId): Result<StoryArc> = error("not needed")
    }

    @Test
    fun testRequestsOnePublisherPerCallInTheGivenOrder() = runTest {
        // Given
        val catalog = PerPublisherCatalog(listOf(dcComic, marvelComic))

        // When
        StreamWeeklyReleasesUseCase(catalog, maxConcurrentRequests = 1)(week, listOf("Marvel", "DC Comics")).toList()

        // Then
        assertEquals(listOf(setOf("Marvel"), setOf("DC Comics")), catalog.requests)
    }

    @Test
    fun testEmitsASnapshotAfterEveryPublisher() = runTest {
        // Given
        val catalog = PerPublisherCatalog(listOf(dcComic, marvelComic))

        // When
        val snapshots = StreamWeeklyReleasesUseCase(catalog, maxConcurrentRequests = 1)(week, listOf("DC Comics", "Marvel")).toList()

        // Then: everything pending, then DC, then both
        assertEquals(listOf(setOf("DC Comics", "Marvel"), setOf("Marvel"), emptySet()), snapshots.map { it.pending })
        assertEquals(listOf(emptyList(), listOf(dcComic), listOf(dcComic, marvelComic)), snapshots.map { it.comicBooks })
        assertTrue(snapshots.last().isComplete)
    }

    @Test
    fun testFastPublishersArriveBeforeASlowOne() = runTest {
        // Given: Marvel is slow
        val catalog = PerPublisherCatalog(listOf(dcComic, marvelComic))
        val marvelGate = CompletableDeferred<Unit>()
        catalog.gates["Marvel"] = marvelGate
        val seen = mutableListOf<WeeklyReleases>()

        // When
        val job = launch { StreamWeeklyReleasesUseCase(catalog)(week, listOf("Marvel", "DC Comics")).collect { seen += it } }
        testScheduler.runCurrent()

        // Then: DC shows while Marvel is still in flight
        assertEquals(listOf(dcComic), seen.last().comicBooks)
        assertEquals(setOf("Marvel"), seen.last().pending)
        marvelGate.complete(Unit)
        job.join()
        assertEquals(listOf(dcComic, marvelComic), seen.last().comicBooks)
    }

    @Test
    fun testNeverHasMoreThanTheLimitInFlight() = runTest {
        // Given: five publishers, all slow
        val publishers = listOf("A", "B", "C", "D", "E")
        val catalog = PerPublisherCatalog(emptyList())
        publishers.forEach { catalog.gates[it] = CompletableDeferred() }

        // When
        val job = launch { StreamWeeklyReleasesUseCase(catalog, maxConcurrentRequests = 2)(week, publishers).collect {} }
        testScheduler.runCurrent()
        publishers.forEach {
            catalog.gates.getValue(it).complete(Unit)
            testScheduler.runCurrent()
        }
        job.join()

        // Then: kept gentle on Metron's rate limit
        assertEquals(2, catalog.maxInFlight)
        assertEquals(5, catalog.requests.size)
    }

    @Test
    fun testAFailedPublisherIsRecordedWithoutStoppingTheRest() = runTest {
        // Given
        val catalog = PerPublisherCatalog(listOf(dcComic, marvelComic))
        catalog.errors["Marvel"] = ApplicationError.Offline

        // When
        val last = StreamWeeklyReleasesUseCase(catalog)(week, listOf("Marvel", "DC Comics")).toList().last()

        // Then
        assertEquals(listOf(dcComic), last.comicBooks)
        assertEquals(mapOf<String, ApplicationError>("Marvel" to ApplicationError.Offline), last.failures)
        assertEquals(setOf("DC Comics"), last.loaded)
    }

    @Test
    fun testRetryOnTopOfASeedKeepsWhatAlreadyLoaded() = runTest {
        // Given: DC loaded earlier and Marvel failed
        val catalog = PerPublisherCatalog(listOf(dcComic, marvelComic))
        val seed = WeeklyReleases(comicBooks = listOf(dcComic), loaded = setOf("DC Comics"), failures = mapOf("Marvel" to ApplicationError.Offline))

        // When
        val last = StreamWeeklyReleasesUseCase(catalog)(week, listOf("Marvel"), seed).toList().last()

        // Then
        assertEquals(listOf(setOf("Marvel")), catalog.requests)
        assertEquals(listOf(dcComic, marvelComic), last.comicBooks)
        assertTrue(last.failures.isEmpty())
    }
}
