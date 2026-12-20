package com.guturner.longbox.server.tagging.ports

import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort
import java.util.UUID

/**
 * The account's list of story arcs, and which comics each is attached to (FEAT-33). Catalog arcs taken off the list
 * are remembered, so the comics' own arcs don't put them back (FEAT-46).
 */
interface UserStoryArcStore {
    /** The user's arcs, by name. */
    suspend fun list(userId: UUID): List<UserStoryArc>
    suspend fun insert(
        userId: UUID,
        arcId: UUID,
        draft: UserStoryArcDraft,
    ): SaveArcResult
    suspend fun update(
        userId: UUID,
        arcId: UUID,
        draft: UserStoryArcDraft,
    ): SaveArcResult

    /** False when the arc isn't the user's. A catalog arc is remembered as taken off, so [addCatalogArcs] skips it. */
    suspend fun delete(
        userId: UUID,
        arcId: UUID,
    ): Boolean

    /** Attaches the arc to those of [entryIds] that are the user's; false when the arc isn't. */
    suspend fun attach(
        userId: UUID,
        arcId: UUID,
        entryIds: List<UUID>,
    ): Boolean

    /** Detaches the arc from the comic, if it was attached; false when the arc isn't the user's. */
    suspend fun detach(
        userId: UUID,
        arcId: UUID,
        entryId: UUID,
    ): Boolean

    /**
     * Puts the catalog [arcs] on the user's list that aren't on it already, under the catalog's name and with no colour
     * or alias (FEAT-46). Arcs the user took off the list stay off. Answers how many it added.
     */
    suspend fun addCatalogArcs(
        userId: UUID,
        arcs: Collection<StoryArcRef>,
    ): Int

    /** Every saved catalog arc, on anyone's list, from a catalog other than [source] (FEAT-45). */
    suspend fun catalogArcsOutside(source: IntegrationId): List<SavedCatalogArc>

    /** Points a saved arc at [catalogId]; false when its user already has that arc saved, so it's left as it was. */
    suspend fun relink(
        arcId: UUID,
        catalogId: StoryArcId,
    ): Boolean

    /** The order the user chose for their list (FIX-98); null until they've chosen one. */
    suspend fun sort(userId: UUID): UserStoryArcSort?

    /** Keeps the order the user chose for their list, in place of any before it. */
    suspend fun saveSort(
        userId: UUID,
        sort: UserStoryArcSort,
    )
}

/** A catalog arc on someone's list, for moving saved arcs between catalogs (FEAT-45). */
data class SavedCatalogArc(
    val arcId: UUID,
    val name: String,
    val catalogId: StoryArcId,
)

/** What came of saving an arc. */
sealed interface SaveArcResult {
    data class Saved(val arc: UserStoryArc) : SaveArcResult

    /** The same catalog arc, or an arc of the user's own with the same name, is already on the list. */
    data object Clash : SaveArcResult

    /** The arc to change isn't the user's. */
    data object NotFound : SaveArcResult
}
