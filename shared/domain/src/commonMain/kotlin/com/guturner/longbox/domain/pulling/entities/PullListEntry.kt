package com.guturner.longbox.domain.pulling.entities

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookIssueNumber
import com.guturner.longbox.domain.common.ComicBookSeriesId

/**
 * A single entry on the user's pull list: every issue from a publisher (minus any excluded
 * titles), or the issues of one series, optionally limited to a range of issue numbers.
 */
sealed interface PullListEntry {

    /** The publisher whose weekly releases have to be fetched to evaluate this entry. */
    val publisherName: String

    data class ByPublisher(
        override val publisherName: String,
        val excludedSeries: List<SeriesExclusion> = emptyList(),
    ) : PullListEntry

    /**
     * [fromIssue] and [toIssue] are inclusive bounds compared with [ComicBookIssueNumber] ordering.
     * A null bound is open-ended, so a null [toIssue] means "every issue from here on".
     */
    data class BySeries(
        val comicBookSeriesId: ComicBookSeriesId,
        val seriesName: String,
        override val publisherName: String,
        val fromIssue: String? = null,
        val toIssue: String? = null,
    ) : PullListEntry

    val displayName: String get() = when (this) {
        is ByPublisher -> publisherName + exclusionSuffix()
        is BySeries -> "$seriesName ($publisherName)" + rangeSuffix()
    }
}

/** A title left out of a [PullListEntry.ByPublisher] entry. Matching is by id; the name is for display. */
data class SeriesExclusion(
    val seriesId: ComicBookSeriesId,
    val seriesName: String,
)

/** Returns true if [comicBook] is covered by this pull-list entry. */
fun PullListEntry.matches(comicBook: ComicBook): Boolean = when (this) {
    is PullListEntry.ByPublisher ->
        comicBook.publisher.name == publisherName && excludedSeries.none { it.seriesId == comicBook.series.id }

    is PullListEntry.BySeries ->
        comicBook.series.id == comicBookSeriesId && covers(comicBook.issueNumber)
}

/** Returns true if [issueNumber] falls within this entry's inclusive issue range. */
fun PullListEntry.BySeries.covers(issueNumber: ComicBookIssueNumber): Boolean {
    val from = fromIssue.asBound()
    val to = toIssue.asBound()
    return (from == null || issueNumber >= from) && (to == null || issueNumber <= to)
}

/** A range is valid when either end is open or the start doesn't come after the end. */
fun isValidIssueRange(
    fromIssue: String?,
    toIssue: String?,
): Boolean {
    val from = fromIssue.asBound()
    val to = toIssue.asBound()
    return from == null || to == null || from <= to
}

/**
 * What makes an entry distinct on the pull list: a publisher is followed once, and a series once per
 * issue range ("#5" and "5" are the same bound). Adding an entry replaces the one with the same key,
 * on this device and on the server.
 */
val PullListEntry.key: String get() = when (this) {
    is PullListEntry.ByPublisher -> "publisher:$publisherName"
    is PullListEntry.BySeries -> "series:${comicBookSeriesId.value}:${fromIssue.asBound() ?: ""}:${toIssue.asBound() ?: ""}"
}

/** Distinct publishers whose releases are needed to evaluate [this] pull list. */
fun List<PullListEntry>.publisherNames(): Set<String> = map { it.publisherName }.sorted().toSet()

/**
 * This pull list without [comicBook]'s series: entries for that series go, and publisher-wide
 * entries for its publisher leave it out from now on.
 */
fun List<PullListEntry>.withoutSeriesOf(comicBook: ComicBook): List<PullListEntry> = mapNotNull { entry ->
    when (entry) {
        is PullListEntry.BySeries -> entry.takeUnless { it.comicBookSeriesId == comicBook.series.id }

        is PullListEntry.ByPublisher -> when {
            entry.publisherName != comicBook.publisher.name -> entry
            entry.excludedSeries.any { it.seriesId == comicBook.series.id } -> entry
            else -> entry.copy(excludedSeries = entry.excludedSeries + SeriesExclusion(comicBook.series.id, comicBook.series.displayName))
        }
    }
}

/** This pull list without anything from [comicBook]'s publisher, whether followed whole or title by title. */
fun List<PullListEntry>.withoutPublisherOf(comicBook: ComicBook): List<PullListEntry> = filterNot { it.publisherName == comicBook.publisher.name }

private fun String?.asBound(): ComicBookIssueNumber? = this?.trim()?.removePrefix("#")?.trim()?.takeIf { it.isNotEmpty() }?.let(::ComicBookIssueNumber)

private fun PullListEntry.ByPublisher.exclusionSuffix(): String = when (excludedSeries.size) {
    0 -> ""
    in 1..MAX_NAMED_EXCLUSIONS -> " · except " + excludedSeries.joinToString(", ") { it.seriesName }
    else -> " · except ${excludedSeries.size} titles"
}

private fun PullListEntry.BySeries.rangeSuffix(): String {
    val from = fromIssue.asBound()
    val to = toIssue.asBound()
    return when {
        from != null && to != null && from.compareTo(to) == 0 -> " · #$from"
        from != null && to != null -> " · #$from–#$to"
        from != null -> " · #$from onward"
        to != null -> " · through #$to"
        else -> ""
    }
}

private const val MAX_NAMED_EXCLUSIONS = 2
