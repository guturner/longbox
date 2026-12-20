package com.guturner.longbox.server.pulling.services

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.pulling.entities.PullList
import com.guturner.longbox.domain.pulling.entities.PullListChange
import com.guturner.longbox.server.pulling.ports.PullListStore
import java.time.LocalDate
import java.util.UUID

/** The account's pull list, shared by all of its devices. */
class PullListService(
    private val store: PullListStore,
    private val today: () -> LocalDate = LocalDate::now,
) {

    suspend fun pullList(userId: UUID): Result<PullList> = runCatching { store.load(userId) }
        .fold(
            onSuccess = { Result.Success(it) },
            onFailure = { Result.Failure(ApplicationError.Unexpected(it.message ?: "load failed")) },
        )

    /**
     * Applies a device's changes in order and returns the pull list as it now stands. Marks only
     * matter for recent release weeks, so older ones are dropped as changes come in.
     */
    suspend fun applyChanges(
        userId: UUID,
        changes: List<PullListChange>,
    ): Result<PullList> {
        PullList.problemWith(changes)?.let { return Result.Failure(ApplicationError.InvalidInput(it)) }
        return runCatching { store.apply(userId, changes, keepMarksFrom = today().minusWeeks(PullList.MARK_WEEKS_KEPT)) }
            .fold(
                onSuccess = { Result.Success(it) },
                onFailure = { Result.Failure(ApplicationError.Unexpected(it.message ?: "apply failed")) },
            )
    }
}
