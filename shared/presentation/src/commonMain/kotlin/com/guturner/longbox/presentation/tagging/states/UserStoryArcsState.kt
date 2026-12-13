package com.guturner.longbox.presentation.tagging.states

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.sorting.entities.StoryArcKey
import com.guturner.longbox.domain.sorting.entities.storyArcKeys
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort
import com.guturner.longbox.presentation.common.UiMessage

/** An arc on the list, with how many of the user's comics are in it (Metron's and attached by hand). */
data class UserStoryArcRow(
    val arc: UserStoryArc,
    val comicCount: Int,
)

/** Whether an arc is attached to the comics being tagged: all of them, some, or none. */
enum class ArcAttachment {
    ALL,
    SOME,
    NONE,
}

/** One row of the attach sheet. */
data class UserStoryArcChoice(
    val arc: UserStoryArc,
    val attachment: ArcAttachment,
)

/** The user's arcs list, and which arcs each comic has been given by hand (FEAT-33). */
data class UserStoryArcsState(
    val rows: List<UserStoryArcRow> = emptyList(),
    val isLoading: Boolean = false,
    val message: UiMessage? = null,
    /** Arcs being attached or detached right now, shown as busy in the sheet. */
    val busyArcIds: Set<UserStoryArcId> = emptySet(),
    /** The order [rows] are in, as the user chose it for every device (FIX-98). */
    val sort: UserStoryArcSort = UserStoryArcSort.DEFAULT,
    /** The arcs attached by hand to each comic that has any. */
    val attachedArcIds: Map<ComicBookCollectionEntryId, Set<UserStoryArcId>> = emptyMap(),
) {
    /** The attach sheet for [entryIds]: every arc on the list, and whether those comics have it. */
    fun choicesFor(entryIds: Collection<ComicBookCollectionEntryId>): List<UserStoryArcChoice> {
        val ids = entryIds.toSet()
        return rows.map { row ->
            val with = ids.count { row.arc.id in attachedArcIds[it].orEmpty() }
            val attachment = when {
                ids.isNotEmpty() && with == ids.size -> ArcAttachment.ALL
                with > 0 -> ArcAttachment.SOME
                else -> ArcAttachment.NONE
            }
            UserStoryArcChoice(row.arc, attachment)
        }
    }

    /** The arcs on the list [entry] is in, by Metron or by hand, for the badges on its cover. */
    fun arcsOn(entry: ComicBookCollectionEntry): List<UserStoryArc> {
        val keys = entry.storyArcKeys()
        return rows.map { it.arc }.filter { StoryArcKey.of(it) in keys }
    }
}
