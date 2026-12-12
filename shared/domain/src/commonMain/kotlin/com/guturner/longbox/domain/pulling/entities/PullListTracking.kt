package com.guturner.longbox.domain.pulling.entities

import com.guturner.longbox.domain.collecting.entities.ComicBook

/**
 * How [comicBook] is on the pull list, for the toggles on its detail page (FEAT-45): its whole series, just this
 * issue, or neither. An issue is a series entry whose range is that one issue, so it shows and matches like any
 * other range ("Batman · #5").
 */
data class PullListTracking(
    val tracksSeries: Boolean,
    val tracksIssue: Boolean,
    /** Another entry that brings this issue in anyway, such as its publisher's or a range, when neither toggle is on. */
    val alsoCoveredBy: PullListEntry?,
) {
    companion object {
        /** The entry that follows [comicBook]'s whole series. */
        fun seriesEntry(comicBook: ComicBook) = PullListEntry.BySeries(
            comicBookSeriesId = comicBook.series.id,
            seriesName = comicBook.series.displayName,
            publisherName = comicBook.publisher.name,
        )

        /** The entry that follows just [comicBook]. */
        fun issueEntry(comicBook: ComicBook) = seriesEntry(comicBook).copy(fromIssue = comicBook.issueNumber.raw, toIssue = comicBook.issueNumber.raw)

        fun of(
            comicBook: ComicBook,
            pullList: List<PullListEntry>,
        ): PullListTracking {
            val series = seriesEntry(comicBook).key
            val issue = issueEntry(comicBook).key
            val tracksSeries = pullList.any { it.key == series }
            val tracksIssue = pullList.any { it.key == issue }
            val other = pullList.firstOrNull { it.key != series && it.key != issue && it.matches(comicBook) }
            return PullListTracking(tracksSeries, tracksIssue, other.takeUnless { tracksSeries || tracksIssue })
        }
    }
}
