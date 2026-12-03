package com.guturner.longbox.presentation.pulling.states

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.pulling.constants.DEFAULT_PULL_LIST_PUBLISHERS
import com.guturner.longbox.domain.pulling.entities.ComicBookReleaseWeek
import com.guturner.longbox.presentation.common.Loadable

data class ComicBookReleaseWeekState(
    val week: ComicBookReleaseWeek,
    val comicBooks: Loadable<List<ComicBook>> = Loadable.Loading,
    /** Publishers currently checked; empty = show all. Defaults to the well-known set. */
    val enabledPublishers: Set<String> = DEFAULT_PULL_LIST_PUBLISHERS,
    /** All publisher names seen in the unfiltered week data, for rendering checkboxes. */
    val availablePublishers: List<String> = emptyList(),
    /** Raw unfiltered list from the catalog — kept so toggling publishers can show/hide without a network round-trip. */
    val allComicBooks: List<ComicBook> = emptyList(),
)
