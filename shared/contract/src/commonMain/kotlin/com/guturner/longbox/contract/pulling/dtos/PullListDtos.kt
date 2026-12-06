package com.guturner.longbox.contract.pulling.dtos

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** One entry on the account's pull list: a whole publisher, or one series in an optional issue range. */
@Serializable
sealed interface PullListEntryDto {
    @Serializable
    @SerialName("publisher")
    data class Publisher(
        val name: String,
        val excludedSeries: List<SeriesExclusionDto> = emptyList(),
    ) : PullListEntryDto

    @Serializable
    @SerialName("series")
    data class Series(
        val id: Long,
        val name: String,
        val publisherName: String,
        val fromIssue: String? = null,
        val toIssue: String? = null,
    ) : PullListEntryDto
}

@Serializable
data class SeriesExclusionDto(
    val id: Long,
    val name: String,
)

@Serializable
enum class PullListMarkKind { PICKED_UP, SKIPPED }

/** A comic marked picked up or skipped in the release week starting on [weekStart] (ISO date). */
@Serializable
data class PullListMarkDto(
    val weekStart: String,
    val comicBookId: Long,
    val kind: PullListMarkKind,
)

/** `GET /api/v1/pull-list`, and the answer to every change: the account's whole pull list. */
@Serializable
data class PullListResponse(
    val entries: List<PullListEntryDto> = emptyList(),
    val marks: List<PullListMarkDto> = emptyList(),
)

/**
 * One edit to the pull list. Each says what the result should be rather than what to toggle, so
 * changes made on several devices, or sent twice, land the same way in any order.
 */
@Serializable
sealed interface PullListChangeDto {
    /** Adds the entry, replacing one with the same key (one per publisher, one per series range). */
    @Serializable
    @SerialName("add_entry")
    data class AddEntry(val entry: PullListEntryDto) : PullListChangeDto

    @Serializable
    @SerialName("remove_entry")
    data class RemoveEntry(val entry: PullListEntryDto) : PullListChangeDto

    @Serializable
    @SerialName("mark")
    data class Mark(
        val mark: PullListMarkDto,
        val marked: Boolean,
    ) : PullListChangeDto
}

/** `POST /api/v1/pull-list/changes`: applied in order; answered with a [PullListResponse]. */
@Serializable
data class PullListChangesRequest(val changes: List<PullListChangeDto>)
