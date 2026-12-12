package com.guturner.longbox.server.tagging.services

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.server.MockCrossReferences
import com.guturner.longbox.server.MockUserStoryArcStore
import kotlinx.coroutines.test.runTest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

class StoryArcRelinkerTest {

    private val store = MockUserStoryArcStore()
    private val crossReferences = MockCrossReferences()
    private val relinker = StoryArcRelinker(store, crossReferences, IntegrationId.COMICVINE)
    private val guy = UUID.randomUUID()

    private val dcKoMetron = StoryArcId(2071)
    private val dcKoComicVine = StoryArcId(61292, IntegrationId.COMICVINE)

    private suspend fun saved(
        name: String,
        catalogId: StoryArcId?,
        userId: UUID = guy,
    ) = UUID.randomUUID().also { store.insert(userId, it, UserStoryArcDraft(name, null, null, null, catalogId)) }

    @Test
    fun testMovesMetronArcsToComicVine() = runTest {
        // Given
        saved("DC K.O.", dcKoMetron)
        crossReferences.arcs[dcKoMetron to IntegrationId.COMICVINE] = dcKoComicVine

        // When
        val outcome = relinker.relink()

        // Then
        assertEquals(StoryArcRelinker.Outcome(moved = 1, unmatched = 0, duplicates = 0, deferred = 0), outcome)
        assertEquals(dcKoComicVine, store.list(guy).single().catalogId)
    }

    @Test
    fun testAnArcComicVineDoesntHaveStaysOnMetron() = runTest {
        // Given
        saved("The Zoo", StoryArcId(77))

        // When / Then
        assertEquals(StoryArcRelinker.Outcome(moved = 0, unmatched = 1, duplicates = 0, deferred = 0), relinker.relink())
        assertEquals(StoryArcId(77), store.list(guy).single().catalogId)
    }

    @Test
    fun testAnArcAlreadySavedFromComicVineIsLeftAlone() = runTest {
        // Given: Guy saved DC K.O. from both catalogs
        saved("DC K.O. (Metron)", dcKoMetron)
        saved("DC K.O.", dcKoComicVine)
        crossReferences.arcs[dcKoMetron to IntegrationId.COMICVINE] = dcKoComicVine

        // When / Then
        assertEquals(StoryArcRelinker.Outcome(moved = 0, unmatched = 0, duplicates = 1, deferred = 0), relinker.relink())
        assertEquals(setOf(dcKoMetron, dcKoComicVine), store.list(guy).map { it.catalogId }.toSet())
    }

    @Test
    fun testArcsOfTheirOwnAndArcsAlreadyHomeAreSkipped() = runTest {
        // Given
        saved("My Reading Order", null)
        saved("DC K.O.", dcKoComicVine)

        // When / Then
        assertEquals(StoryArcRelinker.Outcome(0, 0, 0, 0), relinker.relink())
        assertEquals(emptyList(), crossReferences.asked)
    }

    @Test
    fun testASpentBudgetDefersTheRest() = runTest {
        // Given
        saved("DC K.O.", dcKoMetron)
        saved("The Zoo", StoryArcId(77))
        crossReferences.failure = ApplicationError.RateLimited(3_600)

        // When / Then: one try, then the next start picks up
        assertEquals(StoryArcRelinker.Outcome(moved = 0, unmatched = 0, duplicates = 0, deferred = 1), relinker.relink())
        assertEquals(1, crossReferences.asked.size)
    }

    @Test
    fun testOneFailedLookupDoesntStopTheRest() = runTest {
        // Given
        saved("DC K.O.", dcKoMetron)
        saved("The Zoo", StoryArcId(77))
        crossReferences.failure = ApplicationError.Offline

        // When / Then
        assertEquals(StoryArcRelinker.Outcome(moved = 0, unmatched = 0, duplicates = 0, deferred = 2), relinker.relink())
    }

    @Test
    fun testEveryUsersArcsMove() = runTest {
        // Given
        val other = UUID.randomUUID()
        saved("DC K.O.", dcKoMetron)
        saved("DC K.O.", dcKoMetron, userId = other)
        crossReferences.arcs[dcKoMetron to IntegrationId.COMICVINE] = dcKoComicVine

        // When / Then
        assertEquals(2, relinker.relink().moved)
        assertEquals(dcKoComicVine, store.list(other).single().catalogId)
    }
}
