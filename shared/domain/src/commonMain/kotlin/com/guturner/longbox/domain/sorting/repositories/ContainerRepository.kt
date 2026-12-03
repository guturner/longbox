package com.guturner.longbox.domain.sorting.repositories

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.Container
import kotlinx.coroutines.flow.Flow

interface ContainerRepository {
    fun observeContainers(): Flow<List<Container>>
    suspend fun refreshContainers(): Result<Unit>
    suspend fun createContainer(name: String, kind: ContainerKind, clientMutationId: String? = null): Result<Container>
    suspend fun renameContainer(id: ContainerId, newName: String): Result<Container>
    suspend fun updateContainerLabel(id: ContainerId, label: ContainerLabel?): Result<Container>
    suspend fun reorderContainers(orderedIds: List<ContainerId>): Result<Unit>
    suspend fun reorderComicBookCollectionEntriesInContainer(containerId: ContainerId, orderedComicBookCollectionEntryIds: List<ComicBookCollectionEntryId>): Result<Unit>
    suspend fun deleteContainer(id: ContainerId): Result<Unit>
    suspend fun moveComicBookCollectionEntryToContainer(comicBookCollectionEntryId: ComicBookCollectionEntryId, containerId: ContainerId): Result<ComicBookCollectionEntry>
    suspend fun removeComicBookCollectionEntryFromContainer(comicBookCollectionEntryId: ComicBookCollectionEntryId): Result<ComicBookCollectionEntry>
    /** Locally-stored sparse grid layout. Each index is one slot; null = empty. */
    fun observeContainerSlotMap(): Flow<List<String?>>
    suspend fun updateContainerSlotMap(map: List<String?>)
}
