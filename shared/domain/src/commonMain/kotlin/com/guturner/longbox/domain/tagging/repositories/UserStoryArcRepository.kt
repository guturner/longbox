package com.guturner.longbox.domain.tagging.repositories

import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort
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

    /** How the account's list is ordered (FIX-98); [UserStoryArcSort.DEFAULT] until it's been set. Comes with [refreshArcs]. */
    fun observeSort(): Flow<UserStoryArcSort>

    /** Saves the order for every device. Shows straight away; put back as it was if the server can't save it. */
    suspend fun saveSort(sort: UserStoryArcSort): Result<Unit>
}
