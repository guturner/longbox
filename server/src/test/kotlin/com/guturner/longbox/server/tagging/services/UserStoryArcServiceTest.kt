package com.guturner.longbox.server.tagging.services

import com.guturner.longbox.contract.tagging.dtos.SaveUserStoryArcRequest
import com.guturner.longbox.contract.tagging.dtos.UserStoryArcSortDto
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
import com.guturner.longbox.server.MockUserStoryArcStore
import kotlinx.coroutines.test.runTest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class UserStoryArcServiceTest {

    private val owner = UUID.randomUUID()
    private val stranger = UUID.randomUUID()
    private val store = MockUserStoryArcStore()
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
    fun testEachAccountHasItsOwnList() = runTest {
        // Given
        created()

        // When
        val theirs = service.create(stranger, knightfall.draft())

        // Then
        assertIs<Result.Success<UserStoryArc>>(theirs)
        assertEquals(listOf("Knightfall"), store.list(owner).map { it.name })
    }

    @Test
    fun testUpdateSavesChanges() = runTest {
        // Given
        val arc = created()

        // When
        val updated = service.update(owner, arc.uuid, knightfall.copy(color = "GREEN").draft())

        // Then
        assertEquals(UserStoryArcColor.GREEN, assertIs<Result.Success<UserStoryArc>>(updated).value.color)
        assertEquals(StoryArcId(42), store.list(owner).single().catalogId)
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
    fun testUpdateThatClashesIsRefused() = runTest {
        // Given
        created(SaveUserStoryArcRequest("Reading order"))
        val other = created(SaveUserStoryArcRequest("Favourites"))

        // When
        val result = service.update(owner, other.uuid, SaveUserStoryArcRequest("READING ORDER").draft())

        // Then
        assertEquals(invalid("That arc is already in your arcs, or you have one with that name."), result)
    }

    @Test
    fun testDeleteTakesTheArcOffItsComics() = runTest {
        // Given
        val arc = created()
        val entry = UUID.randomUUID()
        store.entriesOf[owner] = mutableSetOf(entry)
        service.attach(owner, arc.uuid, listOf(entry))

        // When
        val byStranger = service.delete(stranger, arc.uuid)
        val byOwner = service.delete(owner, arc.uuid)

        // Then
        assertEquals(Result.Failure(ApplicationError.NotFound), byStranger)
        assertEquals(Result.Success(Unit), byOwner)
        assertTrue(store.attached.isEmpty())
    }

    @Test
    fun testAttachOnlyReachesYourOwnComics() = runTest {
        // Given
        val arc = created()
        val mine = UUID.randomUUID()
        val theirs = UUID.randomUUID()
        store.entriesOf[owner] = mutableSetOf(mine)

        // When
        val result = service.attach(owner, arc.uuid, listOf(mine, theirs, mine))

        // Then
        assertEquals(Result.Success(Unit), result)
        assertEquals(setOf(UUID.fromString(arc.id.value) to mine), store.attached)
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
    fun testDetach() = runTest {
        // Given
        val arc = created()
        val entry = UUID.randomUUID()
        store.entriesOf[owner] = mutableSetOf(entry)
        service.attach(owner, arc.uuid, listOf(entry))

        // When
        val byStranger = service.detach(stranger, arc.uuid, entry)
        val byOwner = service.detach(owner, arc.uuid, entry)

        // Then
        assertEquals(Result.Failure(ApplicationError.NotFound), byStranger)
        assertEquals(Result.Success(Unit), byOwner)
        assertTrue(store.attached.isEmpty())
    }

    @Test
    fun testStoreFailuresAreUnexpected() = runTest {
        // Given
        store.failure = IllegalStateException("database down")

        // Then
        assertEquals(Result.Failure(ApplicationError.Unexpected("database down")), service.list(owner))
        assertEquals(Result.Failure(ApplicationError.Unexpected("database down")), service.create(owner, knightfall.draft()))
    }

    @Test
    fun testANewArcGetsANewId() = runTest {
        // Given
        val id = UUID.randomUUID()
        val service = UserStoryArcService(store) { id }

        // When
        val arc = assertIs<Result.Success<UserStoryArc>>(service.create(owner, knightfall.draft())).value

        // Then
        assertEquals(id.toString(), arc.id.value)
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
    fun testTheComicsCatalogArcsGoOnTheList() = runTest {
        // Given
        val zeroYear = StoryArcRef(StoryArcId(7), "Zero Year")

        // When
        service.addCatalogArcs(owner, listOf(zeroYear))
        service.addCatalogArcs(owner, emptyList())

        // Then: an empty list isn't sent at all
        assertEquals(listOf("Zero Year"), store.list(owner).map { it.name })
        assertEquals(1, store.addedCatalogArcs.size)
    }

    @Test
    fun testAddingTheComicsArcsNeverFails() = runTest {
        // Given
        store.failure = IllegalStateException("database down")

        // When / Then: only logged
        service.addCatalogArcs(owner, listOf(StoryArcRef(StoryArcId(7), "Zero Year")))
    }

    @Test
    fun testTheSortIsTheAccountsOnceChosen() = runTest {
        // Given
        val byName = UserStoryArcSort(UserStoryArcSortField.NAME, ascending = false)

        // When
        val before = service.sort(owner)
        val saved = service.saveSort(owner, UserStoryArcSortDto("NAME", ascending = false).sort())

        // Then: none until chosen; then the owner's, not anyone else's
        assertEquals(Result.Success(null), before)
        assertEquals(Result.Success(byName), saved)
        assertEquals(Result.Success(byName), service.sort(owner))
        assertEquals(Result.Success(null), service.sort(stranger))
    }

    @Test
    fun testAChosenSortReplacesTheLastOne() = runTest {
        // Given
        service.saveSort(owner, UserStoryArcSortDto("NAME").sort())

        // When
        service.saveSort(owner, UserStoryArcSortDto("ALIAS", ascending = false).sort())

        // Then
        assertEquals(Result.Success(UserStoryArcSort(UserStoryArcSortField.ALIAS, ascending = false)), service.sort(owner))
    }

    @Test
    fun testSortStoreFailuresAreUnexpected() = runTest {
        // Given
        store.failure = IllegalStateException("database down")

        // Then
        assertEquals(Result.Failure(ApplicationError.Unexpected("database down")), service.sort(owner))
        assertEquals(Result.Failure(ApplicationError.Unexpected("database down")), service.saveSort(owner, UserStoryArcSortDto("NAME").sort()))
    }
}

/** The fields as the routes hand them on, read with the contract's mapper. */
private fun SaveUserStoryArcRequest.draft(): UserStoryArcDraft = checkNotNull(UserStoryArcMapper.asUserStoryArcDraft(this))

private fun UserStoryArcSortDto.sort(): UserStoryArcSort = checkNotNull(UserStoryArcMapper.asUserStoryArcSort(this))
