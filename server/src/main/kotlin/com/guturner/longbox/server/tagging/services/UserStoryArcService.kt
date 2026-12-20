package com.guturner.longbox.server.tagging.services

import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort
import com.guturner.longbox.server.tagging.ports.SaveArcResult
import com.guturner.longbox.server.tagging.ports.UserStoryArcStore
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory
import java.util.UUID

/** The account's list of story arcs, shared by all of its devices (FEAT-33). */
class UserStoryArcService(
    private val store: UserStoryArcStore,
    private val newId: () -> UUID = UUID::randomUUID,
) {
    private val log = LoggerFactory.getLogger(UserStoryArcService::class.java)

    suspend fun list(userId: UUID): Result<List<UserStoryArc>> = attempt("list") { Result.Success(store.list(userId)) }

    /** The order the user chose for their list (FIX-98); null until they've chosen one, for the device's default. */
    suspend fun sort(userId: UUID): Result<UserStoryArcSort?> = attempt("sort") { Result.Success(store.sort(userId)) }

    suspend fun saveSort(
        userId: UUID,
        sort: UserStoryArcSort,
    ): Result<UserStoryArcSort> = attempt("save sort") {
        store.saveSort(userId, sort)
        Result.Success(sort)
    }

    suspend fun create(
        userId: UUID,
        draft: UserStoryArcDraft,
    ): Result<UserStoryArc> {
        draft.problem?.let { return invalid(it) }
        return attempt("create") { asResult(store.insert(userId, newId(), draft.trimmed())) }
    }

    suspend fun update(
        userId: UUID,
        arcId: UUID,
        draft: UserStoryArcDraft,
    ): Result<UserStoryArc> {
        draft.problem?.let { return invalid(it) }
        return attempt("update") { asResult(store.update(userId, arcId, draft.trimmed())) }
    }

    suspend fun delete(
        userId: UUID,
        arcId: UUID,
    ): Result<Unit> = attempt("delete") { found(store.delete(userId, arcId)) }

    suspend fun attach(
        userId: UUID,
        arcId: UUID,
        entryIds: List<UUID>,
    ): Result<Unit> {
        if (entryIds.isEmpty() || entryIds.size > MAX_ENTRIES_PER_ATTACH) return invalid("Attach an arc to 1 to $MAX_ENTRIES_PER_ATTACH comics at a time.")
        return attempt("attach") { found(store.attach(userId, arcId, entryIds.distinct())) }
    }

    /**
     * Puts the catalog arcs of the user's comics on their list (FEAT-46), so each can be given a colour or an alias
     * and every comic in it shows it. Called as the collection is listed; a failure is only logged, because the
     * listing mustn't fail over it and the next one tries again.
     */
    suspend fun addCatalogArcs(
        userId: UUID,
        arcs: Collection<StoryArcRef>,
    ) {
        if (arcs.isEmpty()) return
        try {
            val added = store.addCatalogArcs(userId, arcs)
            if (added > 0) log.info("Added {} catalog arcs to a user's list", added)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("Couldn't add the comics' catalog arcs to the list", e)
        }
    }

    suspend fun detach(
        userId: UUID,
        arcId: UUID,
        entryId: UUID,
    ): Result<Unit> = attempt("detach") { found(store.detach(userId, arcId, entryId)) }

    private fun asResult(saved: SaveArcResult): Result<UserStoryArc> = when (saved) {
        is SaveArcResult.Saved -> Result.Success(saved.arc)
        SaveArcResult.Clash -> invalid("That arc is already in your arcs, or you have one with that name.")
        SaveArcResult.NotFound -> Result.Failure(ApplicationError.NotFound)
    }

    private fun found(isUsers: Boolean): Result<Unit> = if (isUsers) Result.Success(Unit) else Result.Failure(ApplicationError.NotFound)

    private fun invalid(message: String) = Result.Failure(ApplicationError.InvalidInput(message))

    private suspend fun <T> attempt(
        action: String,
        block: suspend () -> Result<T>,
    ): Result<T> = runCatching { block() }.getOrElse { Result.Failure(ApplicationError.Unexpected(it.message ?: "$action failed")) }
}

/** A big multi-select; keeps one request from rewriting the whole collection. */
internal const val MAX_ENTRIES_PER_ATTACH = 1_000
