package com.guturner.longbox.testing

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.domain.tagging.entities.UserStoryArcRef
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort
import com.guturner.longbox.domain.tagging.repositories.UserStoryArcRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * The user's arcs list in memory, as the server keeps it, by the rules [UserStoryArcRepositoryContract] holds both this
 * and the real one to: one copy of a catalog arc, one of each name the user made up, sorted by name. Comics show what's
 * changed about their arcs once the [collection] is refreshed.
 */
class FakeUserStoryArcRepository(
    private val collection: FakeComicBookCollectionRepository = FakeComicBookCollectionRepository(),
    initial: List<UserStoryArc> = emptyList(),
) : UserStoryArcRepository {
    val arcs = MutableStateFlow(initial)

    /** The comics each arc was attached to through this repository, and not taken off since. */
    val attached = MutableStateFlow(emptyMap<UserStoryArcId, Set<ComicBookCollectionEntryId>>())
    var refreshCount = 0
    private var arcsCreated = 0

    /** Applies to every call that would reach the server. */
    var error: ApplicationError? = null

    /** Detaching these comics fails, as when the server can't be reached partway through. */
    var failingDetaches = emptySet<ComicBookCollectionEntryId>()

    /** Holds attaching in flight. */
    var attachGate: CompletableDeferred<Unit>? = null

    val sort = MutableStateFlow(UserStoryArcSort.DEFAULT)

    override fun observeSort(): Flow<UserStoryArcSort> = sort
    override suspend fun saveSort(sort: UserStoryArcSort): Result<Unit> {
        error?.let { return Result.Failure(it) }
        this.sort.value = sort
        return Result.Success(Unit)
    }
    override fun observeArcs(): Flow<List<UserStoryArc>> = arcs
    override suspend fun refreshArcs(): Result<Unit> {
        refreshCount++
        return error?.let { Result.Failure(it) } ?: Result.Success(Unit)
    }
    override suspend fun createArc(draft: UserStoryArcDraft): Result<UserStoryArc> = save(UserStoryArcId("arc-${arcsCreated + 1}"), draft).also {
        if (it is Result.Success) arcsCreated++
    }
    override suspend fun updateArc(
        id: UserStoryArcId,
        draft: UserStoryArcDraft,
    ): Result<UserStoryArc> {
        error?.let { return Result.Failure(it) }
        if (!isOnTheList(id)) return Result.Failure(ApplicationError.NotFound)
        val saved = save(id, draft)
        if (saved is Result.Success) changeOnEveryComic { refs -> refs.map { if (it.id == id) saved.value.ref else it } }
        return saved
    }
    override suspend fun deleteArc(id: UserStoryArcId): Result<Unit> {
        error?.let { return Result.Failure(it) }
        arcs.update { list -> list.filterNot { it.id == id } }
        attached.update { it - id }
        changeOnEveryComic { refs -> refs.filterNot { it.id == id } }
        return Result.Success(Unit) // already gone counts as done
    }
    override suspend fun attachArc(
        id: UserStoryArcId,
        entryIds: List<ComicBookCollectionEntryId>,
    ): Result<Unit> {
        attachGate?.await()
        error?.let { return Result.Failure(it) }
        val arc = arcs.value.firstOrNull { it.id == id }?.ref ?: return Result.Failure(ApplicationError.NotFound)
        attached.update { it + (id to it[id].orEmpty() + entryIds) }
        entryIds.forEach { entryId ->
            collection.changeOnServer(entryId) { entry -> entry.copy(userStoryArcs = entry.userStoryArcs.filterNot { it.id == id } + arc) }
        }
        return Result.Success(Unit)
    }
    override suspend fun detachArc(
        id: UserStoryArcId,
        entryId: ComicBookCollectionEntryId,
    ): Result<Unit> {
        error?.let { return Result.Failure(it) }
        if (entryId in failingDetaches) return Result.Failure(ApplicationError.Offline)
        if (!isOnTheList(id)) return Result.Failure(ApplicationError.NotFound)
        attached.update { it + (id to it[id].orEmpty() - entryId) }
        collection.changeOnServer(entryId) { entry -> entry.copy(userStoryArcs = entry.userStoryArcs.filterNot { it.id == id }) }
        return Result.Success(Unit)
    }

    private fun isOnTheList(id: UserStoryArcId) = arcs.value.any { it.id == id }

    private fun save(
        id: UserStoryArcId,
        given: UserStoryArcDraft,
    ): Result<UserStoryArc> {
        error?.let { return Result.Failure(it) }
        given.problem?.let { return Result.Failure(ApplicationError.InvalidInput(it)) }
        val draft = given.trimmed()
        val clashes = arcs.value.any {
            it.id != id && it.catalogId == draft.catalogId && (draft.catalogId != null || it.name.equals(draft.name, ignoreCase = true))
        }
        if (clashes) return Result.Failure(ApplicationError.InvalidInput("That arc is already in your arcs, or you have one with that name."))
        val arc = UserStoryArc(id, draft.name, draft.description, draft.imageUrl, draft.color, draft.catalogId, draft.alias)
        arcs.update { list -> (list.filterNot { it.id == id } + arc).sortedBy { it.name.lowercase() } }
        return Result.Success(arc)
    }

    private fun changeOnEveryComic(change: (List<UserStoryArcRef>) -> List<UserStoryArcRef>) = collection.entries.value.forEach { shown ->
        collection.changeOnServer(shown.id) { it.copy(userStoryArcs = change(it.userStoryArcs)) }
    }
}
