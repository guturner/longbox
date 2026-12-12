package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.MockStoryArcCatalogRepository
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StoryArcCatalogUseCasesTest {

    private val comicVine = MockStoryArcCatalogRepository(IntegrationId.COMICVINE)
    private val metron = MockStoryArcCatalogRepository(IntegrationId.METRON)
    private val owlsComicVine = StoryArc(StoryArcId(55766, IntegrationId.COMICVINE), "Court of Owls", null, null)
    private val owlsMetron = StoryArc(StoryArcId(12), "Court of Owls", null, null)

    @Test
    fun testFindsAnArcInTheCatalogItsIdIsFrom() = runTest {
        // Given
        comicVine.arcs += owlsComicVine
        metron.arcs += owlsMetron
        val find = FindStoryArcUseCase(listOf(comicVine, metron))

        // When / Then
        assertEquals(Result.Success(owlsComicVine), find(owlsComicVine.id))
        assertEquals(Result.Success(owlsMetron), find(owlsMetron.id))
    }

    @Test
    fun testAnArcFromACatalogNotEnabledIsNotFound() = runTest {
        // Given
        val find = FindStoryArcUseCase(listOf(metron))

        // When / Then
        assertEquals(Result.Failure(ApplicationError.NotFound), find(owlsComicVine.id))
    }

    @Test
    fun testSearchesTheFirstCatalog() = runTest {
        // Given
        comicVine.arcs += owlsComicVine
        metron.arcs += owlsMetron
        val search = SearchStoryArcsUseCase(listOf(comicVine, metron))

        // When
        val found = search("owls")

        // Then
        assertEquals(Result.Success(listOf(StoryArcRef(owlsComicVine.id, "Court of Owls"))), found)
        assertTrue(metron.searches.isEmpty())
    }

    @Test
    fun testSearchFallsBackWhenTheFirstFails() = runTest {
        // Given
        comicVine.failure = ApplicationError.RateLimited(3_600)
        metron.arcs += owlsMetron

        // When / Then
        assertEquals(Result.Success(listOf(StoryArcRef(owlsMetron.id, "Court of Owls"))), SearchStoryArcsUseCase(listOf(comicVine, metron))("owls"))
    }

    @Test
    fun testSearchFallsBackWhenTheFirstFindsNothing() = runTest {
        // Given: ComicVine has no arc by that name, Metron does
        metron.arcs += owlsMetron

        // When / Then
        assertEquals(Result.Success(listOf(StoryArcRef(owlsMetron.id, "Court of Owls"))), SearchStoryArcsUseCase(listOf(comicVine, metron))("owls"))
        assertEquals(listOf("owls"), comicVine.searches)
    }

    @Test
    fun testNothingAnywhereIsNothing() = runTest {
        // Given: one finds nothing, the other fails
        metron.failure = ApplicationError.Offline

        // When / Then: an empty answer beats a failure
        assertEquals(Result.Success(emptyList()), SearchStoryArcsUseCase(listOf(comicVine, metron))("owls"))
    }

    @Test
    fun testSearchFailsWhenEveryCatalogDoes() = runTest {
        // Given
        comicVine.failure = ApplicationError.RateLimited(3_600)
        metron.failure = ApplicationError.Offline

        // When / Then: the last failure is the answer
        assertEquals(Result.Failure(ApplicationError.Offline), SearchStoryArcsUseCase(listOf(comicVine, metron))("owls"))
    }

    @Test
    fun testWithArcsSwitchedOffSearchFindsNothing() = runTest {
        assertEquals(Result.Success(emptyList()), SearchStoryArcsUseCase(emptyList())("owls"))
    }
}
