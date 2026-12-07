package com.guturner.longbox.domain.tagging.repositories

import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import kotlinx.coroutines.flow.Flow

/**
 * The account's list of story arcs (FEAT-33), the same on every device. Which comics an arc is
 * attached to comes with the collection, so attaching shows there once the collection refreshes.
 */
interface UserStoryArcRepository {
    /** The list, by name. */
    fun observeArcs(): Flow<List<UserStoryArc>>
    suspend fun refreshArcs(): Result<Unit>
    suspend fun createArc(draft: UserStoryArcDraft): Result<UserStoryArc>
    suspend fun updateArc(
        id: UserStoryArcId,
        draft: UserStoryArcDraft,
    ): Result<UserStoryArc>

    /** Takes the arc off the list and off every comic it was attached to. */
    suspend fun deleteArc(id: UserStoryArcId): Result<Unit>
    suspend fun attachArc(
        id: UserStoryArcId,
        entryIds: List<ComicBookCollectionEntryId>,
    ): Result<Unit>
    suspend fun detachArc(
        id: UserStoryArcId,
        entryId: ComicBookCollectionEntryId,
    ): Result<Unit>
}
