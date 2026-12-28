package com.guturner.longbox.domain.tagging.usecases

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.constants.UserStoryArcColor
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.testing.FakeUserStoryArcRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class SaveUserStoryArcUseCaseTest {

    private val knightfall = UserStoryArc(UserStoryArcId("k"), "Knightfall", catalogId = StoryArcId(42))
    private val mine = UserStoryArc(UserStoryArcId("m"), "Batman reading order")
    private val repository = FakeUserStoryArcRepository(initial = listOf(knightfall, mine))
    private val save = SaveUserStoryArcUseCase(repository)

    @Test
    fun testANewArcIsSavedTrimmed() = runTest {
        // When
        val result = save(UserStoryArcDraft("  Court of Owls ", "  ", color = UserStoryArcColor.BLUE))

        // Then
        val saved = assertIs<Result.Success<UserStoryArc>>(result).value
        assertEquals(UserStoryArcDraft("Court of Owls", color = UserStoryArcColor.BLUE), saved.draft)
        assertEquals(setOf(knightfall, mine, saved), repository.arcs.value.toSet())
    }

    @Test
    fun testAnInvalidArcIsRefused() = runTest {
        // When
        val result = save(UserStoryArcDraft(""))

        // Then
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Give the arc a name.")), result)
        assertEquals(listOf(knightfall, mine), repository.arcs.value)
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

        // Then: neither clashes with itself, and they're by name
        assertIs<Result.Success<UserStoryArc>>(renamed)
        assertIs<Result.Success<UserStoryArc>>(recoloured)
        assertEquals(listOf(mine.copy(color = UserStoryArcColor.GREEN), knightfall.copy(color = UserStoryArcColor.RED)), repository.arcs.value)
    }
}
