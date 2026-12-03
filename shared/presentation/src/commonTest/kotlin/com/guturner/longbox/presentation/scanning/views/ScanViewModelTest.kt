package com.guturner.longbox.presentation.scanning.views

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.collecting.usecases.CheckComicBookOwnershipUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.scanning.usecases.QueueComicBookScanUseCase
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository
import com.guturner.longbox.presentation.scanning.constants.ScanMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ScanViewModelTest {

    /** Behaves like the offline-first repository while roaming: adds are queued on the device. */
    private class RecordingComicBookCollectionRepository : ComicBookCollectionRepository {
        val scans = mutableListOf<String>()
        val entries = MutableStateFlow(emptyList<ComicBookCollectionEntry>())
        override fun observeComicBookCollectionEntries() = entries
        override suspend fun refreshComicBookCollection() = Result.Success(Unit)
        override suspend fun removeComicBookCollectionEntry(id: ComicBookCollectionEntryId) = Result.Success(Unit)
        override suspend fun queueComicBookScan(barcode: ComicBookBarcode, targetContainerId: ContainerId?): Result<ComicBookCollectionEntry> {
            scans += barcode.fullBarcode
            val entry = ComicBookCollectionEntry(ComicBookCollectionEntryId("local-${scans.size}"), barcode.fullBarcode, ComicBookCollectionEntryLifecycleState.PENDING, null, null, 0, isQueuedOnDevice = true)
            entries.value = entries.value + entry
            return Result.Success(entry)
        }
    }

    private object NoOpContainerRepository : ContainerRepository {
        override fun observeContainers(): Flow<List<Container>> = flowOf(emptyList())
        override suspend fun refreshContainers(): Result<Unit> = Result.Success(Unit)
        override suspend fun createContainer(name: String, kind: ContainerKind, clientMutationId: String?): Result<Container> =
            Result.Failure(ApplicationError.Unexpected("stub"))
        override suspend fun renameContainer(id: ContainerId, newName: String): Result<Container> =
            Result.Failure(ApplicationError.Unexpected("stub"))
        override suspend fun deleteContainer(id: ContainerId): Result<Unit> = Result.Success(Unit)
        override suspend fun updateContainerLabel(id: ContainerId, label: ContainerLabel?): Result<Container> =
            Result.Failure(ApplicationError.Unexpected("stub"))
        override suspend fun reorderContainers(orderedIds: List<ContainerId>): Result<Unit> = Result.Success(Unit)
        override suspend fun reorderComicBookCollectionEntriesInContainer(containerId: ContainerId, orderedComicBookCollectionEntryIds: List<ComicBookCollectionEntryId>): Result<Unit> = Result.Success(Unit)
        override suspend fun moveComicBookCollectionEntryToContainer(comicBookCollectionEntryId: ComicBookCollectionEntryId, containerId: ContainerId): Result<ComicBookCollectionEntry> =
            Result.Failure(ApplicationError.Unexpected("stub"))
        override suspend fun removeComicBookCollectionEntryFromContainer(comicBookCollectionEntryId: ComicBookCollectionEntryId): Result<ComicBookCollectionEntry> =
            Result.Failure(ApplicationError.Unexpected("stub"))
        override fun observeContainerSlotMap(): Flow<List<String?>> = flowOf(emptyList())
        override suspend fun updateContainerSlotMap(map: List<String?>) = Unit
    }

    private var now = 0L
    private val repo = RecordingComicBookCollectionRepository()
    private lateinit var viewModel: ScanViewModel

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        viewModel = ScanViewModel(QueueComicBookScanUseCase(repo), CheckComicBookOwnershipUseCase(repo), nowMillis = { now }, containerRepository = NoOpContainerRepository)
    }

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun testCameraRepeatsAreIgnoredWithinWindow() {
        // Given / When
        assertTrue(viewModel.onDetected("759606095582", "00111"))  // accepted; added to sessionCodes
        now += 500
        assertFalse(viewModel.onDetected("759606095582", "00111")) // rejected: within repeat window
        now += 5_000
        // Session de-dup keeps this blocked even after the window expires (ADD mode).
        // The user must close and reopen the scanner to scan the same code again.
        assertFalse(viewModel.onDetected("759606095582", "00111"))

        // Then: only one successful scan
        assertEquals(1, repo.scans.size)
        assertEquals(1, viewModel.state.value.sessionCount)
    }

    @Test
    fun testCheckModeIsNotSessionDeduped() {
        // After adding a comic in ADD mode, switching to CHECK mode and re-scanning it should
        // still produce a fresh ownership result (not be silently blocked by sessionCodes).
        viewModel.onDetected("759606095582", "00111")           // ADD → added, in sessionCodes
        now += 5_000                                            // advance past the repeat window
        viewModel.setMode(ScanMode.CHECK)
        assertTrue(viewModel.onDetected("759606095582", "00111")) // CHECK → allowed, not de-duped
    }

    @Test
    fun testInvalidScanShowsErrorAndCanBeRetriedImmediately() {
        viewModel.onDetected("759606095583", "00111")

        val feedback = viewModel.state.value.recent.first()
        assertTrue(feedback.message.isError)
        assertTrue(viewModel.onDetected("759606095583", "00111"))
        assertTrue(repo.scans.isEmpty())
    }

    @Test
    fun testShopFlowCheckThenBuyWhileRoaming() {
        // Given: in a shop, checking a comic on the shelf
        viewModel.setMode(ScanMode.CHECK)
        viewModel.onDetected("759606095582", "00211")
        assertEquals("Not in your library", viewModel.state.value.ownership?.title)
        assertTrue(repo.scans.isEmpty()) // checking never adds

        // When: decide to buy it
        viewModel.addCheckedComic()

        // Then: queued on the device, and a re-check now says it's owned
        assertEquals(listOf("75960609558200211"), repo.scans)
        assertTrue(viewModel.state.value.recent.first().message.text.contains("saved on this device"))
        now += 10_000
        viewModel.onDetected("759606095582", "00211")
        assertEquals("You own this", viewModel.state.value.ownership?.title)
    }
}
