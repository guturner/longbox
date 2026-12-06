package com.guturner.longbox.data.pulling.mappers

import com.guturner.longbox.data.pulling.entities.StoredPullListEntry
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.SeriesExclusion

/** Reads entries from the device-only pull list kept before the pull list synced (FIX-70). */
object LegacyPullListMapper {
    fun toDomain(entry: StoredPullListEntry): PullListEntry = when (entry) {
        is StoredPullListEntry.Publisher -> PullListEntry.ByPublisher(
            publisherName = entry.name,
            excludedSeries = entry.excludedSeries.map { SeriesExclusion(ComicBookSeriesId(it.id), it.name) },
        )

        is StoredPullListEntry.Series -> PullListEntry.BySeries(
            comicBookSeriesId = ComicBookSeriesId(entry.id),
            seriesName = entry.name,
            publisherName = entry.publisherName,
            fromIssue = entry.fromIssue,
            toIssue = entry.toIssue,
        )
    }
}
