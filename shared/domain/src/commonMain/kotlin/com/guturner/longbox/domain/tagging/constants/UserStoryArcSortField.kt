package com.guturner.longbox.domain.tagging.constants

/** What the user's arcs list can be sorted by (FIX-98). */
enum class UserStoryArcSortField {
    /** The arc's own name: the catalog's, or the one the user gave an arc of their own. */
    NAME,

    /** The user's alias for the arc (FEAT-46), or its name when it has none, the way the boxes are sorted (FEAT-47). */
    ALIAS,
}
