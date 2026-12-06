package com.guturner.longbox.server.pulling.services

import com.guturner.longbox.contract.pulling.dtos.PullListChangeDto
import com.guturner.longbox.contract.pulling.dtos.PullListEntryDto
import com.guturner.longbox.contract.pulling.dtos.PullListResponse
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.pulling.entities.isValidIssueRange
import com.guturner.longbox.server.pulling.persistence.PullListStore
import java.time.LocalDate
import java.util.UUID

/** The account's pull list, shared by all of its devices. */
class PullListService(
    private val store: PullListStore,
    private val today: () -> LocalDate = LocalDate::now,
) {

    suspend fun pullList(userId: UUID): Result<PullListResponse> = runCatching { store.load(userId) }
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
        changes: List<PullListChangeDto>,
    ): Result<PullListResponse> {
        if (changes.size > MAX_PULL_LIST_CHANGES) return Result.Failure(ApplicationError.InvalidInput("Too many pull list changes at once."))
        changes.firstNotNullOfOrNull(::problemWith)?.let { return Result.Failure(ApplicationError.InvalidInput(it)) }
        return runCatching { store.apply(userId, changes, keepMarksFrom = today().minusWeeks(MARK_WEEKS_KEPT)) }
            .fold(
                onSuccess = { Result.Success(it) },
                onFailure = { Result.Failure(ApplicationError.Unexpected(it.message ?: "apply failed")) },
            )
    }

    private fun problemWith(change: PullListChangeDto): String? = when (change) {
        is PullListChangeDto.AddEntry -> problemWith(change.entry)

        is PullListChangeDto.RemoveEntry -> problemWith(change.entry)

        is PullListChangeDto.Mark -> when {
            CalendarDate.parse(change.mark.weekStart) == null -> "That release week isn't a date."
            change.mark.comicBookId <= 0 -> "That comic doesn't exist."
            else -> null
        }
    }

    private fun problemWith(entry: PullListEntryDto): String? = when (entry) {
        is PullListEntryDto.Publisher -> when {
            !entry.name.isReasonableName() -> "That publisher's name isn't valid."
            entry.excludedSeries.size > MAX_EXCLUDED_SERIES -> "That's too many titles to leave out."
            entry.excludedSeries.any { !it.name.isReasonableName() } -> "One of the titles left out has no valid name."
            else -> null
        }

        is PullListEntryDto.Series -> when {
            !entry.name.isReasonableName() || !entry.publisherName.isReasonableName() -> "That title's name isn't valid."
            listOfNotNull(entry.fromIssue, entry.toIssue).any { it.length > MAX_ISSUE_NUMBER_LENGTH } -> "That issue number is too long."
            !isValidIssueRange(entry.fromIssue, entry.toIssue) -> "The first issue has to come before the last."
            else -> null
        }
    }

    private fun String.isReasonableName() = isNotBlank() && length <= MAX_NAME_LENGTH
}

/** Far more than one device saves up offline; keeps one request from rewriting the world. */
internal const val MAX_PULL_LIST_CHANGES = 1_000
internal const val MAX_EXCLUDED_SERIES = 1_000
internal const val MAX_NAME_LENGTH = 200
internal const val MAX_ISSUE_NUMBER_LENGTH = 20

/** Picked-up and skipped marks are kept this many weeks back; the pull list screen shows recent weeks. */
internal const val MARK_WEEKS_KEPT = 8L
