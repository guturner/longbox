package com.guturner.longbox.presentation.collecting.views

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.collecting.usecases.RefreshComicBookCollectionUseCase
import com.guturner.longbox.domain.collecting.usecases.RemoveComicBookFromCollectionUseCase
import com.guturner.longbox.domain.collecting.usecases.ViewComicBookCollectionUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.session.entities.SyncState
import com.guturner.longbox.domain.session.repositories.SyncRepository
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ComicBookCollectionViewModelTest {

    /** Records calls to refreshComicBookCollection() so tests can assert the collection was re-synced. */
    private class RecordingComicBookCollectionRepository : ComicBookCollectionRepository {
        var refreshCount = 0
        override fun observeComicBookCollectionEntries(): Flow<List<ComicBookCollectionEntry>> = flowOf(emptyList())
        override suspend fun refreshComicBookCollection(): Result<Unit> { refreshCount++; return Result.Success(Unit) }
        override suspend fun queueComicBookScan(barcode: ComicBookBarcode, targetContainerId: ContainerId?): Result<ComicBookCollectionEntry> =
            Result.Failure(ApplicationError.Unexpected("stub"))
        override suspend fun removeComicBookCollectionEntry(id: ComicBookCollectionEntryId): Result<Unit> = Result.Success(Unit)
    }

    /** Always returns success for move / remove operations. */
    private class AlwaysSuccessfulContainerRepository : ContainerRepository {
        override fun observeContainers(): Flow<List<Container>> = flowOf(emptyList())
        override suspend fun refreshContainers(): Result<Unit> = Result.Success(Unit)
        override suspend fun createContainer(name: String, kind: ContainerKind, clientMutationId: String?): Result<Container> =
            Result.Failure(ApplicationError.Unexpected("stub"))
        override suspend fun renameContainer(id: ContainerId, newName: String): Result<Container> =
            Result.Failure(ApplicationError.Unexpected("stub"))
        override suspend fun updateContainerLabel(id: ContainerId, label: ContainerLabel?): Result<Container> =
            Result.Failure(ApplicationError.Unexpected("stub"))
        override suspend fun reorderContainers(orderedIds: List<ContainerId>): Result<Unit> = Result.Success(Unit)
        override suspend fun reorderComicBookCollectionEntriesInContainer(containerId: ContainerId, orderedComicBookCollectionEntryIds: List<ComicBookCollectionEntryId>): Result<Unit> = Result.Success(Unit)
        override suspend fun deleteContainer(id: ContainerId): Result<Unit> = Result.Success(Unit)
        override suspend fun moveComicBookCollectionEntryToContainer(comicBookCollectionEntryId: ComicBookCollectionEntryId, containerId: ContainerId): Result<ComicBookCollectionEntry> =
            Result.Success(ComicBookCollectionEntry(comicBookCollectionEntryId, "", ComicBookCollectionEntryLifecycleState.IN_BOX, null, null, 0, containerId = containerId))
        override suspend fun removeComicBookCollectionEntryFromContainer(comicBookCollectionEntryId: ComicBookCollectionEntryId): Result<ComicBookCollectionEntry> =
            Result.Success(ComicBookCollectionEntry(comicBookCollectionEntryId, "", ComicBookCollectionEntryLifecycleState.IN_STACK, null, null, 0))
        override fun observeContainerSlotMap(): Flow<List<String?>> = flowOf(emptyList())
        override suspend fun updateContainerSlotMap(map: List<String?>) = Unit
    }

    private object MockSyncRepository : SyncRepository {
        override val state: StateFlow<SyncState> =
            MutableStateFlow(SyncState(isServerReachable = true, pendingChanges = 0, lastSyncedAtEpochMillis = null))
        override suspend fun syncNow(): Result<Unit> = Result.Success(Unit)
    }

    private lateinit var comicBookCollectionRepository: RecordingComicBookCollectionRepository
    private lateinit var viewModel: ComicBookCollectionViewModel

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        comicBookCollectionRepository = RecordingComicBookCollectionRepository()
        viewModel = ComicBookCollectionViewModel(
            viewComicBookCollectionUseCase = ViewComicBookCollectionUseCase(comicBookCollectionRepository),
            refreshComicBookCollectionUseCase = RefreshComicBookCollectionUseCase(comicBookCollectionRepository),
            removeComicBookFromCollectionUseCase = RemoveComicBookFromCollectionUseCase(comicBookCollectionRepository),
            syncRepository = MockSyncRepository,
            containerRepository = AlwaysSuccessfulContainerRepository(),
        )
    }

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun testMoveToContainerRefreshesCollection() {
        val before = comicBookCollectionRepository.refreshCount
        viewModel.moveToContainer(ComicBookCollectionEntryId("e1"), ContainerId("c1"))
        assertTrue(comicBookCollectionRepository.refreshCount > before,
            "Collection must be refreshed after moveToContainer so the UI updates without a restart")
    }

    @Test
    fun testMoveSelectedToRefreshesCollection() {
        viewModel.enterSelectionMode(ComicBookCollectionEntryId("e1"))
        viewModel.toggleSelection(ComicBookCollectionEntryId("e2"))
        val before = comicBookCollectionRepository.refreshCount
        viewModel.moveSelectedTo(ContainerId("c1"))
        assertTrue(comicBookCollectionRepository.refreshCount > before,
            "Collection must be refreshed after moveSelectedTo so moved comics leave the source container")
    }

    @Test
    fun testRemoveFromContainerRefreshesCollection() {
        val before = comicBookCollectionRepository.refreshCount
        viewModel.removeFromContainer(ComicBookCollectionEntryId("e1"))
        assertTrue(comicBookCollectionRepository.refreshCount > before,
            "Collection must be refreshed after removeFromContainer so the entry moves to unsorted view")
    }
}
