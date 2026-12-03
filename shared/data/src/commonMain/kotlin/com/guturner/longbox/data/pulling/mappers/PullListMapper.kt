package com.guturner.longbox.data.pulling.mappers

import com.guturner.longbox.data.pulling.entities.StoredPullListEntry
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.pulling.entities.PullListEntry

object PullListMapper {
    fun PullListEntry.toStored(): StoredPullListEntry = when (this) {
        is PullListEntry.ByPublisher -> StoredPullListEntry.Publisher(publisherName)
        is PullListEntry.BySeries -> StoredPullListEntry.Series(comicBookSeriesId.value, seriesName, publisherName)
    }

    fun StoredPullListEntry.toDomain(): PullListEntry = when (this) {
        is StoredPullListEntry.Publisher -> PullListEntry.ByPublisher(name)
        is StoredPullListEntry.Series -> PullListEntry.BySeries(ComicBookSeriesId(id), name, publisherName)
    }
}
