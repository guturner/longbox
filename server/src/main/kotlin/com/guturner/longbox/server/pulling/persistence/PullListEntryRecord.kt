package com.guturner.longbox.server.pulling.persistence

import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.SeriesExclusion
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * How a pull list entry is kept in `pull_list_entry.entry`. It's the database's own format, not the API's,
 * so the HTTP contract can change without a data migration. The names match the rows already saved.
 */
@Serializable
internal sealed interface PullListEntryRecord {
    @Serializable
    @SerialName("publisher")
    data class Publisher(
        val name: String,
        val excludedSeries: List<SeriesExclusionRecord> = emptyList(),
    ) : PullListEntryRecord

    @Serializable
    @SerialName("series")
    data class Series(
        val id: Long,
        val name: String,
        val publisherName: String,
        val fromIssue: String? = null,
        val toIssue: String? = null,
    ) : PullListEntryRecord
}

@Serializable
internal data class SeriesExclusionRecord(
    val id: Long,
    val name: String,
)

internal fun PullListEntry.asRecord(): PullListEntryRecord = when (this) {
    is PullListEntry.ByPublisher -> PullListEntryRecord.Publisher(publisherName, excludedSeries.map { SeriesExclusionRecord(it.seriesId.value, it.seriesName) })
    is PullListEntry.BySeries -> PullListEntryRecord.Series(comicBookSeriesId.value, seriesName, publisherName, fromIssue, toIssue)
}

internal fun PullListEntryRecord.asPullListEntry(): PullListEntry = when (this) {
    is PullListEntryRecord.Publisher -> PullListEntry.ByPublisher(name, excludedSeries.map { SeriesExclusion(ComicBookSeriesId(it.id), it.name) })
    is PullListEntryRecord.Series -> PullListEntry.BySeries(ComicBookSeriesId(id), name, publisherName, fromIssue, toIssue)
}
