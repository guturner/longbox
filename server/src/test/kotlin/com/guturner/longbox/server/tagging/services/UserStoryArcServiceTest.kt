package com.guturner.longbox.server.tagging.services

import com.guturner.longbox.contract.tagging.dtos.SaveUserStoryArcRequest
import com.guturner.longbox.contract.tagging.mappers.UserStoryArcMapper
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.tagging.constants.UserStoryArcColor
import com.guturner.longbox.domain.tagging.constants.UserStoryArcSortField
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort
import com.guturner.longbox.server.FakeUserStoryArcStore
import kotlinx.coroutines.test.runTest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class UserStoryArcServiceTest {

    private val owner = UUID.randomUUID()
    private val stranger = UUID.randomUUID()
    private val store = FakeUserStoryArcStore()
    private val service = UserStoryArcService(store)

    private val knightfall = SaveUserStoryArcRequest("Knightfall", "Bane breaks the Bat.", "https://example.com/k.jpg", "RED", catalogId = 42)

    private suspend fun created(
        request: SaveUserStoryArcRequest = knightfall,
        userId: UUID = owner,
    ): UserStoryArc = assertIs<Result.Success<UserStoryArc>>(service.create(userId, request.draft())).value

    private val UserStoryArc.uuid: UUID get() = UUID.fromString(id.value)

    private fun invalid(message: String) = Result.Failure(ApplicationError.InvalidInput(message))

    @Test
    fun testCreateSavesTheArcTrimmed() = runTest {
        // When
        val arc = created(SaveUserStoryArcRequest("  Reading order ", "  ", color = "BLUE"))

        // Then
        assertEquals("Reading order", arc.name)
        assertEquals(null, arc.description)
        assertEquals(UserStoryArcColor.BLUE, arc.color)
        assertEquals(listOf(arc), assertIs<Result.Success<List<UserStoryArc>>>(service.list(owner)).value)
    }

    @Test
    fun testCreateChecksTheFieldsLikeTheApp() = runTest {
        // Then
        assertEquals(invalid("Give the arc a name."), service.create(owner, SaveUserStoryArcRequest(" ").draft()))
        assertEquals(invalid("The image has to be a web address (https://…)."), service.create(owner, knightfall.copy(imageUrl = "javascript:x").draft()))
        assertTrue(store.list(owner).isEmpty())
    }

    @Test
    fun testAMetronArcGoesOnTheListOnce() = runTest {
        // Given
        created()

        // When
        val again = service.create(owner, knightfall.copy(name = "Knightfall Saga").draft())

        // Then
        assertEquals(invalid("That arc is already in your arcs, or you have one with that name."), again)
    }

    @Test
    fun testUpdateRefusesAnotherUsersArcAndBadInput() = runTest {
        // Given
        val arc = created()

        // Then
        assertEquals(Result.Failure(ApplicationError.NotFound), service.update(stranger, arc.uuid, knightfall.draft()))
        assertEquals(invalid("Give the arc a name."), service.update(owner, arc.uuid, knightfall.copy(name = "").draft()))
    }

    @Test
    fun testAttachChecksItsInput() = runTest {
        // Given
        val arc = created()

        // Then
        assertEquals(invalid("Attach an arc to 1 to 1000 comics at a time."), service.attach(owner, arc.uuid, emptyList()))
        assertEquals(
            invalid("Attach an arc to 1 to 1000 comics at a time."),
            service.attach(owner, arc.uuid, List(1_001) { UUID.randomUUID() }),
        )
        assertEquals(Result.Failure(ApplicationError.NotFound), service.attach(stranger, arc.uuid, listOf(UUID.randomUUID())))
    }

    @Test
    fun testStoreFailuresAreUnexpected() = runTest {
        // Given
        store.failure = IllegalStateException("database down")

        // When
        val results = listOf(
            service.list(owner),
            service.create(owner, knightfall.draft()),
            service.sort(owner),
            service.saveSort(owner, UserStoryArcSort(UserStoryArcSortField.NAME)),
        )

        // Then
        results.forEach { assertEquals(Result.Failure(ApplicationError.Unexpected("database down")), it) }
    }

    @Test
    fun testAnAliasIsSavedTrimmedAndChecked() = runTest {
        // When (FEAT-46)
        val arc = created(knightfall.copy(alias = "  Bane Saga "))

        // Then
        assertEquals("Bane Saga", arc.alias)
        assertEquals("Knightfall", arc.name)
        assertEquals(invalid("Aliases are up to 100 characters."), service.update(owner, arc.uuid, knightfall.copy(alias = "a".repeat(101)).draft()))
    }

    @Test
    fun testAddingTheComicsArcsNeverFails() = runTest {
        // Given
        store.failure = IllegalStateException("database down")

        // When / Then: only logged
        service.addCatalogArcs(owner, listOf(StoryArcRef(StoryArcId(7), "Zero Year")))
    }
}

/** The fields as the routes hand them on, read with the contract's mapper. */
private fun SaveUserStoryArcRequest.draft(): UserStoryArcDraft = checkNotNull(UserStoryArcMapper.asUserStoryArcDraft(this))
