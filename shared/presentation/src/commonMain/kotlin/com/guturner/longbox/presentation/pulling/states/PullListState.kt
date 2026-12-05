package com.guturner.longbox.presentation.pulling.states

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.pulling.entities.ComicBookReleaseWeek
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.presentation.common.Loadable

data class PullListState(
    val entries: List<PullListEntry> = emptyList(),
    /** FOLLOWED_PUBLISHERS plus any publishers seen in the user's library, for the picker. */
    val knownPublishers: List<String> = emptyList(),
    val week: ComicBookReleaseWeek,
    /** Comics for [week] that match at least one pull list entry. */
    val comicBooks: Loadable<List<ComicBook>> = Loadable.Loading,
    val checkedComicIds: Set<ComicBookId> = emptySet(),
    val skippedComicIds: Set<ComicBookId> = emptySet(),
    /** Distinct series from the user's collection, available to add to the pull list. */
    val seriesInCollection: List<PullListEntry.BySeries> = emptyList(),
) {
    /** True when comics have been loaded and at least one matched the pull list. */
    val hasComicBooks: Boolean get() = (comicBooks as? Loadable.Ready)?.value?.isNotEmpty() == true
}
