package com.guturner.longbox.server.collecting.services

import com.guturner.longbox.domain.collecting.entities.IssueDetails
import com.guturner.longbox.domain.collecting.usecases.EnrichComicBooksUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.server.Fixtures
import com.guturner.longbox.server.MockIssueDetailsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class IssueDetailsRefresherTest {

    private val comicVine = MockIssueDetailsRepository(IntegrationId.COMICVINE)
    private val metron = MockIssueDetailsRepository(IntegrationId.METRON, catalogsOwn = true)
    private val enrich = EnrichComicBooksUseCase(listOf(comicVine, metron), listOf(comicVine, metron))
    private val comics = (1L..3L).map { Fixtures.comicBook(it) }
    private val sleeps = mutableListOf<Duration>()

    private fun refresher() = IssueDetailsRefresher(enrich, { comics }, pause = 30.seconds, sleep = { sleeps += it })

    @Test
    fun testLooksUpEachComicNotKnownYet() = runTest {
        // Given: ComicVine already knows comic 2
        comicVine.known[ComicBookId(2)] = IssueDetails.NONE

        // When
        val lookedUp = refresher().refreshOnce()

        // Then: Metron's details come with its issues, so only ComicVine is asked, 30 seconds apart
        assertEquals(2, lookedUp)
        assertEquals(listOf(ComicBookId(1), ComicBookId(3)), comicVine.lookedUp)
        assertEquals(listOf(30.seconds, 30.seconds), sleeps)
    }

    @Test
    fun testMetronIsAskedOnlyForIssuesCachedBeforeCharacters() = runTest {
        // Given (FEAT-49): Metron does characters; comic 2 was fetched after FEAT-49, the others before
        val withCharacters = EnrichComicBooksUseCase(listOf(metron), listOf(metron), listOf(metron))
        val library = comics.map { if (it.id == ComicBookId(2)) it.copy(characters = emptyList()) else it }

        // When
        val lookedUp = IssueDetailsRefresher(withCharacters, { library }, pause = 30.seconds, sleep = { sleeps += it }).refreshOnce()

        // Then
        assertEquals(2, lookedUp)
        assertEquals(listOf(ComicBookId(1), ComicBookId(3)), metron.lookedUp)
    }

    @Test
    fun testASecondPassHasNothingToDo() = runTest {
        // Given
        val refresher = refresher()
        refresher.refreshOnce()

        // When / Then
        assertEquals(0, refresher.refreshOnce())
    }

    @Test
    fun testASpentBudgetEndsThePass() = runTest {
        // Given
        comicVine.failure = ApplicationError.RateLimited(3_600)

        // When
        val lookedUp = refresher().refreshOnce()

        // Then: one try, then the rest wait for the next pass
        assertEquals(0, lookedUp)
        assertEquals(1, comicVine.lookedUp.size)
    }

    @Test
    fun testRejectedKeysEndThePass() = runTest {
        // Given
        comicVine.failure = ApplicationError.Unauthorized

        // When / Then
        assertEquals(0, refresher().refreshOnce())
        assertEquals(1, comicVine.lookedUp.size)
    }

    @Test
    fun testOneBadIssueDoesntStopTheRest() = runTest {
        // Given
        comicVine.failure = ApplicationError.Unexpected("ComicVine HTTP 502")

        // When
        refresher().refreshOnce()

        // Then
        assertEquals(3, comicVine.lookedUp.size)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun testRunsInTheBackgroundUntilStopped() = runTest {
        // Given
        val refresher = IssueDetailsRefresher(enrich, { comics }, pause = 1.seconds, idle = 30.minutes)

        // When
        val job = refresher.start(backgroundScope)
        runCurrent()
        advanceTimeBy(5.seconds)

        // Then: one pass done, then it idles
        assertEquals(3, comicVine.lookedUp.size)
        assertTrue(job.isActive)
        job.cancel()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun testAFailedPassIsLoggedAndTheLoopGoesOn() = runTest {
        // Given
        var passes = 0
        val refresher = IssueDetailsRefresher(enrich, { passes++.let { error("database down") } }, pause = 1.seconds, idle = 1.minutes)

        // When
        refresher.start(backgroundScope)
        runCurrent()
        advanceTimeBy(61.seconds)

        // Then
        assertEquals(2, passes)
    }
}
