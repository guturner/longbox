package com.guturner.longbox.domain.tagging.usecases

import com.guturner.longbox.domain.MockUserStoryArcRepository
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.constants.UserStoryArcColor
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SaveUserStoryArcUseCaseTest {

    private val knightfall = UserStoryArc(UserStoryArcId("k"), "Knightfall", catalogId = StoryArcId(42))
    private val mine = UserStoryArc(UserStoryArcId("m"), "Batman reading order")
    private val repository = MockUserStoryArcRepository(listOf(knightfall, mine))
    private val save = SaveUserStoryArcUseCase(repository)

    @Test
    fun testANewArcIsSavedTrimmed() = runTest {
        // When
        val result = save(UserStoryArcDraft("  Court of Owls ", "  ", color = UserStoryArcColor.BLUE))

        // Then
        assertEquals("Court of Owls", assertIs<Result.Success<UserStoryArc>>(result).value.name)
        assertEquals(listOf(UserStoryArcDraft("Court of Owls", color = UserStoryArcColor.BLUE)), repository.created)
    }

    @Test
    fun testAnInvalidArcIsRefused() = runTest {
        // When
        val result = save(UserStoryArcDraft(""))

        // Then
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Give the arc a name.")), result)
        assertTrue(repository.created.isEmpty())
    }

    @Test
    fun testAMetronArcCanOnlyBeSavedOnce() = runTest {
        // When
        val result = save(UserStoryArcDraft("Knightfall Saga", catalogId = StoryArcId(42)))

        // Then
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Knightfall is already in your arcs.")), result)
    }

    @Test
    fun testTwoArcsOfYourOwnCantShareAName() = runTest {
        // When
        val result = save(UserStoryArcDraft("BATMAN reading order"))

        // Then
        assertEquals(Result.Failure(ApplicationError.InvalidInput("You already have an arc called Batman reading order.")), result)
    }

    @Test
    fun testAnArcOfYourOwnMayShareAMetronArcsName() = runTest {
        // When
        val result = save(UserStoryArcDraft("Knightfall"))

        // Then
        assertIs<Result.Success<UserStoryArc>>(result)
    }

    @Test
    fun testEditingAnArcKeepsItsOwnNameAndCatalogId() = runTest {
        // When
        val renamed = save(mine.draft.copy(color = UserStoryArcColor.GREEN), id = mine.id)
        val recoloured = save(knightfall.draft.copy(color = UserStoryArcColor.RED), id = knightfall.id)

        // Then: neither clashes with itself
        assertIs<Result.Success<UserStoryArc>>(renamed)
        assertIs<Result.Success<UserStoryArc>>(recoloured)
        assertEquals(listOf(mine.id, knightfall.id), repository.updated.map { it.first })
        assertTrue(repository.created.isEmpty())
    }
}
