package com.guturner.longbox.server.tagging.services

import com.guturner.longbox.contract.tagging.dtos.SaveUserStoryArcRequest
import com.guturner.longbox.contract.tagging.mappers.UserStoryArcMapper
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.server.tagging.persistence.SaveArcResult
import com.guturner.longbox.server.tagging.persistence.UserStoryArcStore
import java.util.UUID

/** The account's list of story arcs, shared by all of its devices (FEAT-33). */
class UserStoryArcService(
    private val store: UserStoryArcStore,
    private val newId: () -> UUID = UUID::randomUUID,
) {

    suspend fun list(userId: UUID): Result<List<UserStoryArc>> = attempt("list") { Result.Success(store.list(userId)) }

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
