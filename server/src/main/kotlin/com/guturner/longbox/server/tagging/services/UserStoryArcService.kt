package com.guturner.longbox.server.tagging.services

import com.guturner.longbox.contract.tagging.dtos.SaveUserStoryArcRequest
import com.guturner.longbox.contract.tagging.dtos.UserStoryArcSortDto
import com.guturner.longbox.contract.tagging.mappers.UserStoryArcMapper
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort
import com.guturner.longbox.server.tagging.persistence.SaveArcResult
import com.guturner.longbox.server.tagging.persistence.UserStoryArcStore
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
        request: UserStoryArcSortDto,
    ): Result<UserStoryArcSort> {
        val sort = UserStoryArcMapper.asUserStoryArcSort(request) ?: return invalid("Arcs can be sorted by name or alias.")
        return attempt("save sort") {
            store.saveSort(userId, sort)
            Result.Success(sort)
        }
    }

    suspend fun create(
        userId: UUID,
        request: SaveUserStoryArcRequest,
    ): Result<UserStoryArc> {
        val draft = draftOf(request) ?: return invalid(problemWith(request))
        return attempt("create") { asResult(store.insert(userId, newId(), draft)) }
    }

    suspend fun update(
        userId: UUID,
        arcId: String,
        request: SaveUserStoryArcRequest,
    ): Result<UserStoryArc> {
        val id = uuidOf(arcId) ?: return Result.Failure(ApplicationError.NotFound)
        val draft = draftOf(request) ?: return invalid(problemWith(request))
        return attempt("update") { asResult(store.update(userId, id, draft)) }
    }

    suspend fun delete(
        userId: UUID,
        arcId: String,
    ): Result<Unit> {
        val id = uuidOf(arcId) ?: return Result.Failure(ApplicationError.NotFound)
        return attempt("delete") { found(store.delete(userId, id)) }
    }

    suspend fun attach(
        userId: UUID,
        arcId: String,
        entryIds: List<String>,
    ): Result<Unit> {
        val id = uuidOf(arcId) ?: return Result.Failure(ApplicationError.NotFound)
        if (entryIds.isEmpty() || entryIds.size > MAX_ENTRIES_PER_ATTACH) return invalid("Attach an arc to 1 to $MAX_ENTRIES_PER_ATTACH comics at a time.")
        val entries = entryIds.map { uuidOf(it) ?: return invalid("One of those comics hasn't synced yet.") }
        return attempt("attach") { found(store.attach(userId, id, entries.distinct())) }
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
        arcId: String,
        entryId: String,
    ): Result<Unit> {
        val id = uuidOf(arcId) ?: return Result.Failure(ApplicationError.NotFound)
        val entry = uuidOf(entryId) ?: return Result.Failure(ApplicationError.NotFound)
        return attempt("detach") { found(store.detach(userId, id, entry)) }
    }

    /** The checked, trimmed fields, or null when the client sent something the app wouldn't. */
    private fun draftOf(request: SaveUserStoryArcRequest) = UserStoryArcMapper.asUserStoryArcDraft(request)?.takeIf { it.problem == null }?.trimmed()

    private fun problemWith(request: SaveUserStoryArcRequest): String =
        UserStoryArcMapper.asUserStoryArcDraft(request)?.problem ?: "That isn't one of the arc colours."

    private fun asResult(saved: SaveArcResult): Result<UserStoryArc> = when (saved) {
        is SaveArcResult.Saved -> Result.Success(saved.arc)
        SaveArcResult.Clash -> invalid("That arc is already in your arcs, or you have one with that name.")
        SaveArcResult.NotFound -> Result.Failure(ApplicationError.NotFound)
    }

    private fun found(isUsers: Boolean): Result<Unit> = if (isUsers) Result.Success(Unit) else Result.Failure(ApplicationError.NotFound)

    private fun invalid(message: String) = Result.Failure(ApplicationError.InvalidInput(message))

    private fun uuidOf(id: String): UUID? = runCatching { UUID.fromString(id) }.getOrNull()

    private suspend fun <T> attempt(
        action: String,
        block: suspend () -> Result<T>,
    ): Result<T> = runCatching { block() }.getOrElse { Result.Failure(ApplicationError.Unexpected(it.message ?: "$action failed")) }
}

/** A big multi-select; keeps one request from rewriting the whole collection. */
internal const val MAX_ENTRIES_PER_ATTACH = 1_000
