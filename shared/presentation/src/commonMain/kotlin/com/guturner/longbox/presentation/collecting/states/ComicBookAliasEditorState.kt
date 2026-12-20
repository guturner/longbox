package com.guturner.longbox.presentation.collecting.states

import com.guturner.longbox.domain.collecting.entities.ComicBookAlias
import com.guturner.longbox.presentation.common.UiMessage

/**
 * The editor for the user's own title and issue number for a comic (FEAT-48), opened from the pencil on its page.
 * Blank fields mean the catalog's.
 */
data class ComicBookAliasEditorState(
    val title: String = "",
    val issueNumber: String = "",
    val isSaving: Boolean = false,
    /** Why the last save failed, such as being away from the server. */
    val message: UiMessage? = null,
) {
    val alias: ComicBookAlias get() = ComicBookAlias(title, issueNumber)

    /** Why it can't be saved as typed, such as a title too long. */
    val problem: String? get() = alias.problem

    val canSave: Boolean get() = !isSaving && problem == null

    companion object {
        /** The editor opened on [alias] as it stands. */
        fun of(alias: ComicBookAlias) = ComicBookAliasEditorState(alias.title.orEmpty(), alias.issueNumber.orEmpty())
    }
}
