package com.guturner.longbox.presentation.pulling.states

import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.SeriesExclusion
import com.guturner.longbox.domain.pulling.entities.isValidIssueRange
import com.guturner.longbox.presentation.common.Loadable

/** What the user is adding: every issue from a publisher, or one title. */
enum class PullListEntryKind { PUBLISHER, TITLE }

enum class PullListBuilderStep {
    /** Step 1: pick Publisher or Title, then search for and choose one. */
    CHOOSE,

    /** Step 2, titles only: an optional issue range. */
    ISSUE_RANGE,

    /** Step 3, publishers only: titles to leave out. */
    EXCLUSIONS,
}

data class PullListBuilderState(
    val step: PullListBuilderStep = PullListBuilderStep.CHOOSE,
    val kind: PullListEntryKind = PullListEntryKind.PUBLISHER,
    val query: String = "",
    val publisherResults: Loadable<List<ComicBookPublisher>> = Loadable.Ready(emptyList()),
    val seriesResults: Loadable<List<ComicBookSeriesSummary>> = Loadable.Ready(emptyList()),

    /** Shown before the user types: publishers and titles already in their collection. */
    val suggestedPublishers: List<ComicBookPublisher> = emptyList(),
    val suggestedSeries: List<ComicBookSeriesSummary> = emptyList(),
    val selectedPublisher: ComicBookPublisher? = null,
    val selectedSeries: ComicBookSeriesSummary? = null,
    val fromIssue: String = "",
    val toIssue: String = "",
    val exclusionQuery: String = "",

    /** The chosen publisher's titles matching [exclusionQuery]; all of them (a page) while it's blank. */
    val exclusionResults: Loadable<List<ComicBookSeriesSummary>> = Loadable.Ready(emptyList()),
    val excludedSeries: List<SeriesExclusion> = emptyList(),
) {
    val isRangeValid: Boolean get() = isValidIssueRange(fromIssue, toIssue)

    /** The entry this builder would add right now, or null until there's a valid one. */
    val draft: PullListEntry? get() = when (step) {
        PullListBuilderStep.CHOOSE -> null

        PullListBuilderStep.ISSUE_RANGE -> selectedSeries?.takeIf { isRangeValid }?.let { series ->
            PullListEntry.BySeries(
                comicBookSeriesId = series.id,
                seriesName = series.displayName,
                publisherName = series.publisher.name,
                fromIssue = fromIssue.asIssueBound(),
                toIssue = toIssue.asIssueBound(),
            )
        }

        PullListBuilderStep.EXCLUSIONS -> selectedPublisher?.let { PullListEntry.ByPublisher(it.name, excludedSeries) }
    }
}

/** "#12 " and "12" are the same bound; a blank one is open-ended. */
private fun String.asIssueBound(): String? = trim().removePrefix("#").trim().ifEmpty { null }
