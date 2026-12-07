package com.guturner.longbox.domain.sorting.entities

import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcRef

/**
 * One story arc to filter by (FEAT-33): one of Metron's, or one of the user's own. Both share the
 * story arc filter, so its menu lists them together.
 */
sealed interface StoryArcKey {
    /** One of Metron's arcs: the comics Metron puts in it, and any the user attached to it by hand. */
    data class Catalog(val id: StoryArcId) : StoryArcKey

    /** An arc of the user's own: the comics they attached to it. */
    data class Custom(val id: UserStoryArcId) : StoryArcKey

    companion object {
        /** A saved Metron arc filters as Metron's, so the menu doesn't list it twice. */
        fun of(arc: UserStoryArcRef): StoryArcKey = arc.catalogId?.let(::Catalog) ?: Custom(arc.id)

        fun of(arc: UserStoryArc): StoryArcKey = of(arc.ref)
    }
}
