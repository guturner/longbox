package com.guturner.longbox.domain.tagging.entities

import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.constants.UserStoryArcColor

/**
 * A story arc on the user's list (FEAT-33): one of the catalog's ([catalogId] set), saved by the user or added
 * for them because one of their comics is in it (FEAT-46), or one of their own. Both have the catalog's fields,
 * plus an optional [color] for the badge on its comics and an optional [alias], the user's own name for it to sort
 * and search by. The list is the account's, the same on every device.
 */
data class UserStoryArc(
    val id: UserStoryArcId,
    val name: String,
    val description: String? = null,
    val imageUrl: String? = null,
    val color: UserStoryArcColor? = null,
    val catalogId: StoryArcId? = null,
    /** The user's own name for the arc (FEAT-46); [name] stays the catalog's. Null for none. */
    val alias: String? = null,
) {
    /** The arc as it's attached to a comic. */
    val ref: UserStoryArcRef get() = UserStoryArcRef(id, name, color, catalogId)

    /** The fields as they stand, to edit. */
    val draft: UserStoryArcDraft get() = UserStoryArcDraft(name, description, imageUrl, color, catalogId, alias)

    /** What the user calls it: the [alias] if it has one, else its [name]. */
    val displayName: String get() = alias ?: name

    companion object {
        /**
         * The order the user's list shows arcs in (FIX-98): by what they're called, so an arc with an alias is
         * filed under its alias, the way the boxes are (FEAT-47). Case doesn't matter; same-named arcs go by
         * catalog name, then id, so the order never shifts between loads.
         */
        val DISPLAY_ORDER: Comparator<UserStoryArc> =
            compareBy<UserStoryArc> { it.displayName.lowercase() }
                .thenBy { it.name.lowercase() }
                .thenBy { it.id.value }
    }
}

/** An arc on the user's list as attached to a comic: enough for its badge and the filter. */
data class UserStoryArcRef(
    val id: UserStoryArcId,
    val name: String,
    val color: UserStoryArcColor? = null,
    val catalogId: StoryArcId? = null,
)

/** The fields of an arc to save: a new one, or changes to one on the list. */
data class UserStoryArcDraft(
    val name: String,
    val description: String? = null,
    val imageUrl: String? = null,
    val color: UserStoryArcColor? = null,
    val catalogId: StoryArcId? = null,
    val alias: String? = null,
) {
    /** Surrounding spaces trimmed, and blank description, image or alias left out, as is an alias the same as the name. */
    fun trimmed(): UserStoryArcDraft {
        val trimmedName = name.trim()
        return copy(
            name = trimmedName,
            description = description?.trim()?.ifEmpty { null },
            imageUrl = imageUrl?.trim()?.ifEmpty { null },
            alias = alias?.trim()?.ifEmpty { null }?.takeUnless { it == trimmedName },
        )
    }

    /** Why it can't be saved, as a message for the user; null if it can. Checked on the device and the server alike. */
    val problem: String?
        get() {
            val draft = trimmed()
            return when {
                draft.name.isEmpty() -> "Give the arc a name."
                draft.name.length > MAX_NAME_LENGTH -> "Arc names are up to $MAX_NAME_LENGTH characters."
                (draft.alias?.length ?: 0) > MAX_NAME_LENGTH -> "Aliases are up to $MAX_NAME_LENGTH characters."
                (draft.description?.length ?: 0) > MAX_DESCRIPTION_LENGTH -> "Descriptions are up to $MAX_DESCRIPTION_LENGTH characters."
                draft.imageUrl != null && !draft.imageUrl.isWebAddress() -> "The image has to be a web address (https://…)."
                draft.catalogId != null && draft.catalogId.value <= 0 -> "That arc isn't in the catalog."
                else -> null
            }
        }

    companion object {
        const val MAX_NAME_LENGTH = 100
        const val MAX_DESCRIPTION_LENGTH = 2_000
        const val MAX_IMAGE_URL_LENGTH = 500

        private fun String.isWebAddress(): Boolean =
            length <= MAX_IMAGE_URL_LENGTH && (startsWith("https://") || startsWith("http://")) && none { it.isWhitespace() }
    }
}
