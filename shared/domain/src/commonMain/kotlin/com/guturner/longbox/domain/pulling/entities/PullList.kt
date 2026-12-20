package com.guturner.longbox.domain.pulling.entities

import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.pulling.constants.PullListMarkKind

/** The account's whole pull list, as every device sees it: entries in the order they were first added, marks by week. */
data class PullList(
    val entries: List<PullListEntry> = emptyList(),
    val marks: List<PullListMark> = emptyList(),
) {
    companion object {
        /** Far more than one device saves up offline; keeps one batch from rewriting the world. */
        const val MAX_CHANGES = 1_000
        const val MAX_EXCLUDED_SERIES = 1_000
        const val MAX_NAME_LENGTH = 200
        const val MAX_ISSUE_NUMBER_LENGTH = 20

        /** Picked-up and skipped marks are kept this many weeks back; the pull list screen shows recent weeks. */
        const val MARK_WEEKS_KEPT = 8L

        /** Why [changes] can't be applied, as a message for the user; null if they can. One bad change fails the batch. */
        fun problemWith(changes: List<PullListChange>): String? = when {
            changes.size > MAX_CHANGES -> "Too many pull list changes at once."
            else -> changes.firstNotNullOfOrNull { it.problem }
        }
    }
}

/** A comic marked picked up or skipped in the release week starting on [weekStart]. */
data class PullListMark(
    val weekStart: CalendarDate,
    val comicBookId: ComicBookId,
    val kind: PullListMarkKind,
)

/**
 * One edit to the pull list. Each says what the result should be rather than what to toggle, so
 * changes made on several devices, or sent twice, land the same way in any order.
 */
sealed interface PullListChange {
    /** Adds the entry, replacing the one with the same [PullListEntry.key]. */
    data class AddEntry(val entry: PullListEntry) : PullListChange

    data class RemoveEntry(val entry: PullListEntry) : PullListChange

    data class Mark(
        val mark: PullListMark,
        val marked: Boolean,
    ) : PullListChange

    /** Why this change can't be applied, as a message for the user; null if it can. */
    val problem: String?
        get() = when (this) {
            is AddEntry -> entry.problem
            is RemoveEntry -> entry.problem
            is Mark -> "That comic doesn't exist.".takeIf { mark.comicBookId.value <= 0 }
        }
}

/** Why this entry can't be on the pull list, as a message for the user; null if it can. */
val PullListEntry.problem: String?
    get() = when (this) {
        is PullListEntry.ByPublisher -> when {
            !publisherName.isReasonableName() -> "That publisher's name isn't valid."
            excludedSeries.size > PullList.MAX_EXCLUDED_SERIES -> "That's too many titles to leave out."
            excludedSeries.any { !it.seriesName.isReasonableName() } -> "One of the titles left out has no valid name."
            else -> null
        }

        is PullListEntry.BySeries -> when {
            !seriesName.isReasonableName() || !publisherName.isReasonableName() -> "That title's name isn't valid."
            listOfNotNull(fromIssue, toIssue).any { it.length > PullList.MAX_ISSUE_NUMBER_LENGTH } -> "That issue number is too long."
            !isValidIssueRange(fromIssue, toIssue) -> "The first issue has to come before the last."
            else -> null
        }
    }

private fun String.isReasonableName() = isNotBlank() && length <= PullList.MAX_NAME_LENGTH
