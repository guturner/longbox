package com.guturner.longbox.presentation.pulling.states

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.pulling.constants.DEFAULT_NEW_RELEASE_PUBLISHERS
import com.guturner.longbox.domain.pulling.entities.ComicBookReleaseWeek
import com.guturner.longbox.presentation.common.Loadable

data class ComicBookReleaseWeekState(
    val week: ComicBookReleaseWeek,
    val comicBooks: Loadable<List<ComicBook>> = Loadable.Loading,
    /** Publishers currently checked; empty = show all. Defaults to every publisher the app knows. */
    val enabledPublishers: Set<String> = DEFAULT_NEW_RELEASE_PUBLISHERS,
    /** All publisher names seen in the unfiltered week data, for rendering checkboxes. */
    val availablePublishers: List<String> = emptyList(),
    /** Raw unfiltered list from the catalog — kept so toggling publishers can show/hide without a network round-trip. */
    val allComicBooks: List<ComicBook> = emptyList(),
)
