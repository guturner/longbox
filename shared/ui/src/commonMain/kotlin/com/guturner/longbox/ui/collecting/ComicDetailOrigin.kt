package com.guturner.longbox.ui.collecting

/**
 * Where a comic's detail page was opened from (FEAT-34). From the library it's one of the user's comics, with
 * every action; from New Releases or the Pull List it's a comic being browsed, so the actions that manage copies
 * in the collection are hidden, and so is tracking the series from the pull list that already has it.
 */
enum class ComicDetailOrigin {
    LIBRARY,
    NEW_RELEASES,
    PULL_LIST,
    ;

    /** Attach arcs to, move and remove the copies the user owns. */
    val managesCopies: Boolean get() = this == LIBRARY

    /** "+ Track this series on pull list". */
    val offersTrackSeries: Boolean get() = this != PULL_LIST
}
