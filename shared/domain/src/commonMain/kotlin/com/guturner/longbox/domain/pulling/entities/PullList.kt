package com.guturner.longbox.domain.pulling.entities

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.common.ComicBookSeriesId

/**
 * A single entry on the user's pull list — either every issue from a publisher
 * or every issue of a specific series.
 */
sealed interface PullListEntry {

    data class ByPublisher(
        val publisherName: String
    ) : PullListEntry

    data class BySeries(
        val comicBookSeriesId: ComicBookSeriesId,
        val seriesName: String,
        val publisherName: String
    ) : PullListEntry

    val displayName: String get() = when (this) {
        is ByPublisher -> publisherName
        is BySeries -> "$seriesName (${publisherName})"
    }
}

/** Returns true if [comicBook] is covered by this pull-list entry. */
fun PullListEntry.matches(comicBook: ComicBook): Boolean = when (this) {
    is PullListEntry.ByPublisher -> comicBook.publisher.name == publisherName
    is PullListEntry.BySeries -> comicBook.series.id == comicBookSeriesId
}
