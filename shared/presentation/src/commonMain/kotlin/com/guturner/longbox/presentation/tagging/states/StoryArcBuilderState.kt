package com.guturner.longbox.presentation.tagging.states

import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.constants.UserStoryArcColor
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.UiMessage

/** Where a new arc comes from: Metron's catalog, or the user's own. */
enum class StoryArcSource {
    CATALOG,
    CUSTOM,
}

enum class StoryArcBuilderStep {
    /** Step 1: search Metron's arcs, or choose to make one of your own. */
    CHOOSE,

    /** Step 2: the arc's fields (a Metron arc's are its own; the colour and alias are yours to pick), then save. */
    DETAILS,
}

/** The "add an arc" builder, also used to edit an arc on the list (FEAT-33). */
data class StoryArcBuilderState(
    val step: StoryArcBuilderStep = StoryArcBuilderStep.CHOOSE,
    val source: StoryArcSource = StoryArcSource.CATALOG,
    val query: String = "",
    val results: Loadable<List<StoryArcRef>> = Loadable.Ready(emptyList()),

    /** Shown before the user types: Metron arcs their comics are in that aren't on the list yet. */
    val suggested: List<StoryArcRef> = emptyList(),

    /** Metron arcs already on the list, marked as such in the results. */
    val savedCatalogIds: Set<StoryArcId> = emptySet(),

    /** The chosen Metron arc as the catalog describes it, while it loads. */
    val catalogArc: Loadable<StoryArc>? = null,

    /** The arc being edited; null when adding one. */
    val editingId: UserStoryArcId? = null,
    val name: String = "",
    val description: String = "",
    val imageUrl: String = "",
    val color: UserStoryArcColor? = null,
    val catalogId: StoryArcId? = null,

    /** The user's own name for the arc, to sort and search by (FEAT-46); blank for none. */
    val alias: String = "",
    val isSaving: Boolean = false,
    val message: UiMessage? = null,

    /** Saved: the builder can close. */
    val isDone: Boolean = false,
) {
    val draft: UserStoryArcDraft get() = UserStoryArcDraft(name, description, imageUrl, color, catalogId, alias)

    /** Why it can't be saved yet, once something's been typed. */
    val problem: String? get() = draft.problem

    val canSave: Boolean get() = step == StoryArcBuilderStep.DETAILS && !isSaving && problem == null
}
