package com.guturner.longbox.presentation

import com.guturner.longbox.domain.barcode.ComicBarcode
import com.guturner.longbox.domain.model.CollectionEntry
import com.guturner.longbox.domain.model.Container
import com.guturner.longbox.domain.model.ContainerId
import com.guturner.longbox.domain.model.ContainerKind
import com.guturner.longbox.domain.model.ContainerLabel
import com.guturner.longbox.domain.model.EntryId
import com.guturner.longbox.domain.model.EntryState
import com.guturner.longbox.domain.model.Outcome
import com.guturner.longbox.domain.repository.CollectionRepository
import com.guturner.longbox.domain.repository.ContainerRepository
import com.guturner.longbox.domain.repository.SyncController
import com.guturner.longbox.domain.repository.SyncState
import com.guturner.longbox.domain.usecase.ObserveLibraryUseCase
import com.guturner.longbox.domain.usecase.RefreshCollectionUseCase
import com.guturner.longbox.domain.usecase.RemoveFromCollectionUseCase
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

/**
 * Regression tests for FIX-53: comic moves must trigger a collection refresh immediately,
 * not just on the next app start.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModelTest {

    /** Records calls to refresh() so tests can assert the collection was re-synced. */
    private class RecordingCollectionRepository : CollectionRepository {
        var refreshCount = 0
        override fun observeEntries(): Flow<List<CollectionEntry>> = flowOf(emptyList())
        override suspend fun refresh(): Outcome<Unit> { refreshCount++; return Outcome.Success(Unit) }
        override suspend fun addScan(barcode: ComicBarcode, targetContainerId: ContainerId?): Outcome<CollectionEntry> =
            Outcome.Failure(com.guturner.longbox.domain.model.DomainError.Unexpected("stub"))
        override suspend fun remove(id: EntryId): Outcome<Unit> = Outcome.Success(Unit)
    }

    /** Always returns success for move / remove operations. */
    private class SuccessContainerRepository : ContainerRepository {
        override fun observeContainers(): Flow<List<Container>> = flowOf(emptyList())
        override suspend fun refresh(): Outcome<Unit> = Outcome.Success(Unit)
        override suspend fun createContainer(name: String, kind: ContainerKind, clientMutationId: String?): Outcome<Container> =
            Outcome.Failure(com.guturner.longbox.domain.model.DomainError.Unexpected("stub"))
        override suspend fun renameContainer(id: ContainerId, newName: String): Outcome<Container> =
            Outcome.Failure(com.guturner.longbox.domain.model.DomainError.Unexpected("stub"))
        override suspend fun updateLabel(id: ContainerId, label: ContainerLabel?): Outcome<Container> =
            Outcome.Failure(com.guturner.longbox.domain.model.DomainError.Unexpected("stub"))
        override suspend fun reorderContainers(orderedIds: List<ContainerId>): Outcome<Unit> = Outcome.Success(Unit)
        override suspend fun reorderEntries(containerId: ContainerId, orderedEntryIds: List<EntryId>): Outcome<Unit> = Outcome.Success(Unit)
        override suspend fun deleteContainer(id: ContainerId): Outcome<Unit> = Outcome.Success(Unit)
        override suspend fun moveToContainer(entryId: EntryId, containerId: ContainerId): Outcome<CollectionEntry> =
            Outcome.Success(CollectionEntry(entryId, "", EntryState.IN_BOX, null, null, 0, containerId = containerId))
        override suspend fun removeFromContainer(entryId: EntryId): Outcome<CollectionEntry> =
            Outcome.Success(CollectionEntry(entryId, "", EntryState.IN_STACK, null, null, 0))
        override fun observeShelfBreaks(): Flow<Set<ContainerId>> = flowOf(emptySet())
        override suspend fun addShelfBreak(id: ContainerId) = Unit
        override suspend fun removeShelfBreak(id: ContainerId) = Unit
    }

    private object FakeSyncController : SyncController {
        override val state: StateFlow<SyncState> =
            MutableStateFlow(SyncState(serverReachable = true, pendingChanges = 0, lastSyncedAtEpochMillis = null))
        override suspend fun syncNow(): Outcome<Unit> = Outcome.Success(Unit)
    }

    private lateinit var collectionRepo: RecordingCollectionRepository
    private lateinit var viewModel: LibraryViewModel

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        collectionRepo = RecordingCollectionRepository()
        viewModel = LibraryViewModel(
            observeLibrary = ObserveLibraryUseCase(collectionRepo),
            refreshCollection = RefreshCollectionUseCase(collectionRepo),
            removeFromCollection = RemoveFromCollectionUseCase(collectionRepo),
            sync = FakeSyncController,
            containers = SuccessContainerRepository(),
        )
    }

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun testMoveToContainerRefreshesCollection() {
        val before = collectionRepo.refreshCount
        viewModel.moveToContainer(EntryId("e1"), ContainerId("c1"))
        assertTrue(collectionRepo.refreshCount > before,
            "Collection must be refreshed after moveToContainer so the UI updates without a restart")
    }

    @Test
    fun testMoveSelectedToRefreshesCollection() {
        viewModel.enterSelectionMode(EntryId("e1"))
        viewModel.toggleSelection(EntryId("e2"))
        val before = collectionRepo.refreshCount
        viewModel.moveSelectedTo(ContainerId("c1"))
        assertTrue(collectionRepo.refreshCount > before,
            "Collection must be refreshed after moveSelectedTo so moved comics leave the source container")
    }

    @Test
    fun testRemoveFromContainerRefreshesCollection() {
        val before = collectionRepo.refreshCount
        viewModel.removeFromContainer(EntryId("e1"))
        assertTrue(collectionRepo.refreshCount > before,
            "Collection must be refreshed after removeFromContainer so the entry moves to unsorted view")
    }
}
