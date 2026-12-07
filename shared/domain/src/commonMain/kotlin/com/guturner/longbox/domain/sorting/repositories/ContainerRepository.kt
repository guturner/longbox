package com.guturner.longbox.domain.sorting.repositories

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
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
