package com.guturner.longbox.domain.sorting.entities

import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.sorting.constants.ComicBookDividerColor

/**
 * A divider standing in a box between comics (FEAT-47), with an optional [title] on its tab. [position] is its
 * place among everything in the box, dividers included, counting from 0; it stays there whatever the box's order,
 * and each divider takes the room of one comic.
 */
data class ComicBookDivider(
    val id: ComicBookDividerId,
    val title: String,
    val color: ComicBookDividerColor,
    val position: Int,
) {
    /** The fields as they stand, to edit. */
    val draft: ComicBookDividerDraft get() = ComicBookDividerDraft(title, color)
}

/** What a divider says and looks like, to add one or change it. */
data class ComicBookDividerDraft(
    val title: String = "",
    val color: ComicBookDividerColor = ComicBookDividerColor.BLACK,
) {
    /** Surrounding spaces trimmed; a blank title is no title. */
    fun trimmed(): ComicBookDividerDraft = copy(title = title.trim())

    /** Why it can't be saved, as a message for the user; null if it can. Checked on the device and the server alike. */
    val problem: String?
        get() = if (trimmed().title.length > MAX_TITLE_LENGTH) "Divider titles are up to $MAX_TITLE_LENGTH characters." else null

    companion object {
        /** About as much as fits on the tab. */
        const val MAX_TITLE_LENGTH = 12
    }
}
