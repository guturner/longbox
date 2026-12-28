package com.guturner.longbox.testing

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort
import com.guturner.longbox.domain.tagging.repositories.UserStoryArcRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * The user's arcs list in memory, as the server keeps it: one copy of a Metron arc, sorted by name. Comics show the
 * arcs attached to them once the [collection] is refreshed.
 */
class FakeUserStoryArcRepository(
    private val collection: FakeComicBookCollectionRepository = FakeComicBookCollectionRepository(),
    initial: List<UserStoryArc> = emptyList(),
) : UserStoryArcRepository {
    val arcs = MutableStateFlow(initial)
    var refreshCount = 0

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
    override suspend fun createArc(draft: UserStoryArcDraft): Result<UserStoryArc> {
        error?.let { return Result.Failure(it) }
        val arc = UserStoryArc(
            UserStoryArcId("arc-${arcs.value.size + 1}"),
            draft.name,
            draft.description,
            draft.imageUrl,
            draft.color,
            draft.catalogId,
            draft.alias,
        )
        arcs.update { (it + arc).sortedBy { a -> a.name.lowercase() } }
        return Result.Success(arc)
    }
    override suspend fun updateArc(
        id: UserStoryArcId,
        draft: UserStoryArcDraft,
    ): Result<UserStoryArc> {
        error?.let { return Result.Failure(it) }
        val arc = UserStoryArc(id, draft.name, draft.description, draft.imageUrl, draft.color, draft.catalogId, draft.alias)
        arcs.update { list -> list.map { if (it.id == id) arc else it } }
        return Result.Success(arc)
    }
    override suspend fun deleteArc(id: UserStoryArcId): Result<Unit> {
        error?.let { return Result.Failure(it) }
        arcs.update { list -> list.filterNot { it.id == id } }
        return Result.Success(Unit)
    }
    override suspend fun attachArc(
        id: UserStoryArcId,
        entryIds: List<ComicBookCollectionEntryId>,
    ): Result<Unit> {
        attachGate?.await()
        error?.let { return Result.Failure(it) }
        val arc = arcs.value.firstOrNull { it.id == id }?.ref ?: return Result.Failure(ApplicationError.NotFound)
        entryIds.forEach { entryId -> collection.changeOnServer(entryId) { it.copy(userStoryArcs = it.userStoryArcs + arc) } }
        return Result.Success(Unit)
    }
    override suspend fun detachArc(
        id: UserStoryArcId,
        entryId: ComicBookCollectionEntryId,
    ): Result<Unit> {
        error?.let { return Result.Failure(it) }
        if (entryId in failingDetaches) return Result.Failure(ApplicationError.Offline)
        collection.changeOnServer(entryId) { entry -> entry.copy(userStoryArcs = entry.userStoryArcs.filterNot { it.id == id }) }
        return Result.Success(Unit)
    }
}
