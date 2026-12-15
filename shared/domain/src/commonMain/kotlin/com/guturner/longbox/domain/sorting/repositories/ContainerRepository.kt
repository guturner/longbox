package com.guturner.longbox.domain.sorting.repositories

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.ComicBookDividerDraft
import com.guturner.longbox.domain.sorting.entities.Container
import kotlinx.coroutines.flow.Flow

interface ContainerRepository {
    fun observeContainers(): Flow<List<Container>>
    suspend fun refreshContainers(): Result<Unit>
    suspend fun createContainer(
        name: String,
        kind: ContainerKind,
        clientMutationId: String? = null,
    ): Result<Container>
    suspend fun renameContainer(
        id: ContainerId,
        newName: String,
    ): Result<Container>
    suspend fun updateContainerLabel(
        id: ContainerId,
        label: ContainerLabel?,
    ): Result<Container>
    suspend fun reorderContainers(orderedIds: List<ContainerId>): Result<Unit>

    /** Saves how [id]'s comics are ordered, for every device on the account; an empty [sort] goes back to the default order. */
    suspend fun updateContainerEntrySort(
        id: ContainerId,
        sort: ComicBookCollectionSortSpec,
    ): Result<Container>
    suspend fun deleteContainer(id: ContainerId): Result<Unit>

    /** The order the whole library shows in, the same on every device (FIX-99); empty for the default order. */
    fun observeLibrarySort(): Flow<ComicBookCollectionSortSpec>

    /**
     * Shows [sort] for the whole library at once and saves it for every device on the account (FIX-99); an empty
     * [sort] goes back to the default order. If it can't be saved, the order before it comes back.
     */
    suspend fun updateLibrarySort(sort: ComicBookCollectionSortSpec): Result<Unit>

    /**
     * Puts a divider in box [id] at [position] among everything in it (FEAT-47), for every device on the account.
     * Answers the box as it now stands, its dividers' positions fitted around the new one. Needs the server.
     */
    suspend fun addDivider(
        id: ContainerId,
        draft: ComicBookDividerDraft,
        position: Int,
    ): Result<Container>

    /** Changes what divider [dividerId] in box [id] says and its colour; answers the box as it now stands. */
    suspend fun updateDivider(
        id: ContainerId,
        dividerId: ComicBookDividerId,
        draft: ComicBookDividerDraft,
    ): Result<Container>

    /** Moves divider [dividerId] in box [id] to [position]; answers the box as it now stands. */
    suspend fun moveDivider(
        id: ContainerId,
        dividerId: ComicBookDividerId,
        position: Int,
    ): Result<Container>

    /** Takes divider [dividerId] out of box [id]; answers the box as it now stands. */
    suspend fun removeDivider(
        id: ContainerId,
        dividerId: ComicBookDividerId,
    ): Result<Container>
    suspend fun moveComicBookCollectionEntryToContainer(
        comicBookCollectionEntryId: ComicBookCollectionEntryId,
        containerId: ContainerId,
    ): Result<ComicBookCollectionEntry>
    suspend fun removeComicBookCollectionEntryFromContainer(comicBookCollectionEntryId: ComicBookCollectionEntryId): Result<ComicBookCollectionEntry>

    /**
     * The account's shelf layout, the same on every device: each index is one slot, null = empty.
     * Derived from each container's [Container.sortOrder] (its 1-based slot).
     */
    fun observeContainerSlotMap(): Flow<List<String?>>

    /** Shows [map] at once and saves it for the account; if the server can't be reached it's saved on the next refresh. */
    suspend fun updateContainerSlotMap(map: List<String?>)
}
