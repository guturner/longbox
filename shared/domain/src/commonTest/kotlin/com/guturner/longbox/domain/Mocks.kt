package com.guturner.longbox.domain

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.scanning.repositories.ComicBookBarcodeRepository
import com.guturner.longbox.domain.scanning.repositories.ComicBookScanRepository
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

class MockComicBookCollectionRepository(initial: List<ComicBookCollectionEntry> = emptyList()) :
    ComicBookCollectionRepository,
    ComicBookScanRepository {
    val entries = MutableStateFlow(initial)
    val scanned = mutableListOf<ComicBookBarcode>()

    override fun observeComicBookCollectionEntries(): Flow<List<ComicBookCollectionEntry>> = entries
    override suspend fun refreshComicBookCollection(): Result<Unit> = Result.Success(Unit)

    override suspend fun queueComicBookScan(
        barcode: ComicBookBarcode,
        targetContainerId: ContainerId?,
    ): Result<ComicBookCollectionEntry> {
        scanned += barcode

        val entry = ComicBookCollectionEntry(
            ComicBookCollectionEntryId("s${scanned.size}"),
            barcode.fullBarcode,
            ComicBookCollectionEntryLifecycleState.PENDING,
            null,
            null,
            0,
        )
        entries.value += entry

        return Result.Success(entry)
    }

    override suspend fun removeComicBookCollectionEntry(id: ComicBookCollectionEntryId): Result<Unit> {
        entries.value = entries.value.filterNot { it.id == id }
        return Result.Success(Unit)
    }
}

class MockComicBookBarcodeRepository(private val byCode: Map<String, ComicBook>) : ComicBookBarcodeRepository {
    val queried = mutableListOf<String>()

    override suspend fun findComicBookByBarcode(barcode: String): Result<ComicBook?> {
        queried += barcode
        return Result.Success(byCode[barcode])
    }
}

/** Serves [containers] as the cached container list; the use cases under test only read it. */
class MockContainerRepository(initial: List<Container> = emptyList()) : ContainerRepository {
    val containers = MutableStateFlow(initial)

    override fun observeContainers(): Flow<List<Container>> = containers
    override suspend fun refreshContainers(): Result<Unit> = Result.Success(Unit)
    override suspend fun createContainer(
        name: String,
        kind: ContainerKind,
        clientMutationId: String?,
    ): Result<Container> = error("not used")
    override suspend fun renameContainer(
        id: ContainerId,
        newName: String,
    ): Result<Container> = error("not used")
    override suspend fun updateContainerLabel(
        id: ContainerId,
        label: ContainerLabel?,
    ): Result<Container> = error("not used")
    override suspend fun reorderContainers(orderedIds: List<ContainerId>): Result<Unit> = error("not used")
    override suspend fun updateContainerEntrySort(
        id: ContainerId,
        sort: ComicBookCollectionSortSpec,
    ): Result<Container> = error("not used")
    override suspend fun deleteContainer(id: ContainerId): Result<Unit> = error("not used")
    override suspend fun moveComicBookCollectionEntryToContainer(
        comicBookCollectionEntryId: ComicBookCollectionEntryId,
        containerId: ContainerId,
    ): Result<ComicBookCollectionEntry> = error("not used")
    override suspend fun removeComicBookCollectionEntryFromContainer(comicBookCollectionEntryId: ComicBookCollectionEntryId): Result<ComicBookCollectionEntry> =
        error("not used")
    override fun observeContainerSlotMap(): Flow<List<String?>> = error("not used")
    override suspend fun updateContainerSlotMap(map: List<String?>) = error("not used")
}
