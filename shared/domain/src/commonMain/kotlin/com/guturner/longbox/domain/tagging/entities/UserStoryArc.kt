package com.guturner.longbox.domain.tagging.entities

import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.constants.UserStoryArcColor

/**
 * A story arc on the user's list (FEAT-33): one of Metron's they saved ([catalogId] set), or one of
 * their own. Both have Metron's fields, plus an optional [color] for the badge on its comics. The
 * list is the account's, the same on every device.
 */
data class UserStoryArc(
    val id: UserStoryArcId,
    val name: String,
    val description: String? = null,
    val imageUrl: String? = null,
    val color: UserStoryArcColor? = null,
    val catalogId: StoryArcId? = null,
) {
    /** The arc as it's attached to a comic. */
    val ref: UserStoryArcRef get() = UserStoryArcRef(id, name, color, catalogId)

    /** The fields as they stand, to edit. */
    val draft: UserStoryArcDraft get() = UserStoryArcDraft(name, description, imageUrl, color, catalogId)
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
) {
    /** Surrounding spaces trimmed, and blank description or image left out. */
    fun trimmed(): UserStoryArcDraft = copy(
        name = name.trim(),
        description = description?.trim()?.ifEmpty { null },
        imageUrl = imageUrl?.trim()?.ifEmpty { null },
    )

    /** Why it can't be saved, as a message for the user; null if it can. Checked on the device and the server alike. */
    val problem: String?
        get() {
            val draft = trimmed()
            return when {
                draft.name.isEmpty() -> "Give the arc a name."
                draft.name.length > MAX_NAME_LENGTH -> "Arc names are up to $MAX_NAME_LENGTH characters."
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
