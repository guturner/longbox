package com.guturner.longbox.data.pulling.mappers

import com.guturner.longbox.data.pulling.entities.StoredPullListEntry
import com.guturner.longbox.data.pulling.entities.StoredSeriesExclusion
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.SeriesExclusion

object PullListMapper {
    fun PullListEntry.toStored(): StoredPullListEntry = when (this) {
        is PullListEntry.ByPublisher -> StoredPullListEntry.Publisher(
            name = publisherName,
            excludedSeries = excludedSeries.map { StoredSeriesExclusion(it.seriesId.value, it.seriesName) },
        )

        is PullListEntry.BySeries -> StoredPullListEntry.Series(
            id = comicBookSeriesId.value,
            name = seriesName,
            publisherName = publisherName,
            fromIssue = fromIssue,
            toIssue = toIssue,
        )
    }

    fun StoredPullListEntry.toDomain(): PullListEntry = when (this) {
        is StoredPullListEntry.Publisher -> PullListEntry.ByPublisher(
            publisherName = name,
            excludedSeries = excludedSeries.map { SeriesExclusion(ComicBookSeriesId(it.id), it.name) },
        )

        is StoredPullListEntry.Series -> PullListEntry.BySeries(
            comicBookSeriesId = ComicBookSeriesId(id),
            seriesName = name,
            publisherName = publisherName,
            fromIssue = fromIssue,
            toIssue = toIssue,
        )
    }
}
