package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.Fixtures
import com.guturner.longbox.domain.MockIssueDetailsRepository
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.IssueDetails
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.collecting.repositories.IssueDetailsRepository
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EnrichComicBooksUseCaseTest {

    private val comicVine = MockIssueDetailsRepository(IntegrationId.COMICVINE)

    /** Answers with each comic's own details, as Metron does. */
    private val metron = object : IssueDetailsRepository {
        override val source = IntegrationId.METRON

        override suspend fun cachedIssueDetails(comicBooks: Collection<ComicBook>): Map<ComicBookId, IssueDetails> =
            comicBooks.associate { it.id to IssueDetails(it.summary, it.storyArcs) }

        override suspend fun findIssueDetails(comicBook: ComicBook): Result<IssueDetails> = Result.Success(IssueDetails(comicBook.summary, comicBook.storyArcs))
    }

    private val metronArc = Fixtures.absolutePowerStoryArc
    private val comicVineArc = StoryArcRef(StoryArcId(61292, IntegrationId.COMICVINE), "DC K.O.")
    private val first = Fixtures.comicBook(1, Fixtures.batmanComicBookSeries, "1", arcs = listOf(metronArc)).copy(summary = "Metron's.")
    private val second = Fixtures.comicBook(2, Fixtures.batmanComicBookSeries, "2", arcs = listOf(metronArc)).copy(summary = "Metron's too.")

    private val comicVineFirst = EnrichComicBooksUseCase(listOf(comicVine, metron), listOf(comicVine, metron))

    @Test
    fun testKnownDetailsWinAndOthersFallBack() = runTest {
        // Given: ComicVine knows the first comic only
        comicVine.known[first.id] = IssueDetails("ComicVine's.", listOf(comicVineArc))

        // When
        val enriched = comicVineFirst.cached(listOf(first, second))

        // Then: and nothing was asked of ComicVine
        assertEquals(listOf("ComicVine's.", "Metron's too."), enriched.map { it.summary })
        assertEquals(listOf(listOf(comicVineArc), listOf(metronArc)), enriched.map { it.storyArcs })
        assertTrue(comicVine.lookedUp.isEmpty())
    }

    @Test
    fun testSummaryAndArcsCanComeFromDifferentProviders() = runTest {
        // Given: ComicVine has a summary but no arcs, and summaries list ComicVine first while arcs list Metron first
        comicVine.known[first.id] = IssueDetails("ComicVine's.", emptyList())
        val enrich = EnrichComicBooksUseCase(summaries = listOf(comicVine, metron), storyArcs = listOf(metron, comicVine))

        // When
        val enriched = enrich.cached(listOf(first)).single()

        // Then
        assertEquals("ComicVine's.", enriched.summary)
        assertEquals(listOf(metronArc), enriched.storyArcs)
    }

    @Test
    fun testAnEmptyListSwitchesADetailOff() = runTest {
        // Given
        val off = EnrichComicBooksUseCase(summaries = emptyList(), storyArcs = emptyList())

        // When
        val enriched = off.cached(listOf(first)).single()

        // Then
        assertEquals(null, enriched.summary)
        assertEquals(emptyList(), enriched.storyArcs)
        assertTrue(off.providers.isEmpty())
    }

    @Test
    fun testComicVineOnlyShowsNothingUntilItAnswers() = runTest {
        // Given
        val comicVineOnly = EnrichComicBooksUseCase(listOf(comicVine), listOf(comicVine))

        // When / Then
        assertEquals(null, comicVineOnly.cached(listOf(first)).single().summary)
    }

    @Test
    fun testNoComicsIsNoComics() = runTest {
        assertEquals(emptyList(), comicVineFirst.cached(emptyList()))
    }

    @Test
    fun testFreshAsksEachProviderAtMostOnce() = runTest {
        // Given
        comicVine.lookups[first.id] = IssueDetails("ComicVine's.", listOf(comicVineArc))

        // When
        val enriched = comicVineFirst.fresh(first)

        // Then: one lookup serves both summary and arcs
        assertEquals("ComicVine's.", enriched.summary)
        assertEquals(listOf(comicVineArc), enriched.storyArcs)
        assertEquals(listOf(first.id), comicVine.lookedUp)
    }

    @Test
    fun testFreshSkipsAFailingProvider() = runTest {
        // Given
        comicVine.failure = ApplicationError.RateLimited(3_600)

        // When
        val enriched = comicVineFirst.fresh(first)

        // Then
        assertEquals("Metron's.", enriched.summary)
        assertEquals(listOf(metronArc), enriched.storyArcs)
        assertEquals(1, comicVine.lookedUp.size)
    }

    @Test
    fun testFreshFallsBackWhenTheFirstHasNothing() = runTest {
        assertEquals("Metron's.", comicVineFirst.fresh(first).summary)
    }

    @Test
    fun testProvidersAreListedOnce() {
        assertEquals(listOf(IntegrationId.COMICVINE, IntegrationId.METRON), comicVineFirst.providers.map { it.source })
    }

    @Test
    fun testNotLookedUp() = runTest {
        // Given
        comicVine.known[ComicBookId(1)] = IssueDetails.NONE

        // When / Then
        assertEquals(listOf(second), comicVineFirst.notLookedUp(comicVine, listOf(first, second)))
        assertEquals(emptyList(), comicVineFirst.notLookedUp(metron, listOf(first, second)))
    }
}
