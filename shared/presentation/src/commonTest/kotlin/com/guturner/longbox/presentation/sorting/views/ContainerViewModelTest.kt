package com.guturner.longbox.presentation.sorting.views

import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.labeling.constants.ContainerLabelLogo
import com.guturner.longbox.domain.labeling.constants.ContainerLabelTextPosition
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.StoryArcAliases
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.presentation.Fixtures
import com.guturner.longbox.presentation.MockComicBookCollectionRepository
import com.guturner.longbox.presentation.MockContainerRepository
import com.guturner.longbox.presentation.common.toUiMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ContainerViewModelTest {

    private val containerRepository = MockContainerRepository()
    private val comicBookCollectionRepository = MockComicBookCollectionRepository()

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /**
     * Builds the view model and subscribes to [ContainerViewModel.state] the way the screen does —
     * it's WhileSubscribed, so without a collector it never leaves its initial value.
     */
    private fun TestScope.viewModel(): ContainerViewModel {
        val vm = ContainerViewModel(containerRepository, comicBookCollectionRepository.entries)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        return vm
    }

    private fun ContainerViewModel.slotIds() = state.value.slotMap.map { it?.value }

    @Test
    fun testInitRefreshesContainers() = runTest {
        // Given / When
        val vm = viewModel()

        // Then
        assertEquals(1, containerRepository.refreshContainersCount)
        assertFalse(vm.state.value.isLoading)
    }

    @Test
    fun testShowsLoadingWhileRefreshing() = runTest {
        // Given: the server is slow to answer
        val gate = CompletableDeferred<Unit>()
        containerRepository.refreshContainersGate = gate

        // When
        val vm = viewModel()

        // Then
        assertTrue(vm.state.value.isLoading)
        gate.complete(Unit)
        testScheduler.runCurrent()
        assertFalse(vm.state.value.isLoading)
    }

    @Test
    fun testContainersAreOrderedBySortOrderThenAge() = runTest {
        // Given
        containerRepository.containers.value = listOf(
            Fixtures.container("c", sortOrder = 2, createdAtEpochMillis = 1),
            Fixtures.container("b", sortOrder = 1, createdAtEpochMillis = 20),
            Fixtures.container("a", sortOrder = 1, createdAtEpochMillis = 10),
        )

        // When
        val vm = viewModel()

        // Then
        assertEquals(listOf("a", "b", "c"), vm.state.value.containers.map { it.id.value })
    }

    @Test
    fun testEntryCountsComeFromTheLibrary() = runTest {
        // Given: the server's counts are stale; the local library is the truth
        containerRepository.containers.value = listOf(
            Fixtures.container("box", kind = ContainerKind.LONG_BOX, entryCount = 99),
            Fixtures.container("stack", entryCount = 99),
        )
        comicBookCollectionRepository.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("e1"), containerId = ContainerId("box")),
            Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("e2"), containerId = ContainerId("box")),
            Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("e3")),
        )

        // When
        val vm = viewModel()

        // Then
        assertEquals(mapOf("box" to 2, "stack" to 0), vm.state.value.containers.associate { it.id.value to it.entryCount })
    }

    @Test
    fun testEntryCountsUpdateWhenTheLibraryChanges() = runTest {
        // Given
        containerRepository.containers.value = listOf(Fixtures.container("box", kind = ContainerKind.LONG_BOX))
        val vm = viewModel()

        // When: a comic is scanned into the box
        comicBookCollectionRepository.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("e1"), containerId = ContainerId("box")),
        )

        // Then
        assertEquals(1, vm.state.value.containersById.getValue(ContainerId("box")).entryCount)
    }

    @Test
    fun testContainersAreGroupedByKind() = runTest {
        // Given
        containerRepository.containers.value = listOf(
            Fixtures.container("stack"),
            Fixtures.container("short", kind = ContainerKind.SHORT_BOX),
            Fixtures.container("long", kind = ContainerKind.LONG_BOX),
        )

        // When
        val vm = viewModel()

        // Then
        val state = vm.state.value
        assertEquals(listOf("stack"), state.stacks.map { it.id.value })
        assertEquals(listOf("short"), state.shortBoxes.map { it.id.value })
        assertEquals(listOf("long"), state.longBoxes.map { it.id.value })
        assertEquals(setOf("stack", "short", "long"), state.containersById.keys.map { it.value }.toSet())
    }

    @Test
    fun testWithoutSavedLayoutContainersFillSlotsInOrder() = runTest {
        // Given
        containerRepository.containers.value = listOf(Fixtures.container("a", sortOrder = 1), Fixtures.container("b", sortOrder = 2))

        // When
        val vm = viewModel()

        // Then
        assertEquals(listOf("a", "b"), vm.slotIds())
    }

    @Test
    fun testSavedLayoutDropsDeletedContainersAndAppendsNewOnes() = runTest {
        // Given: the saved shelf still names a deleted container, and doesn't know about "a" yet
        containerRepository.containers.value = listOf(Fixtures.container("a", sortOrder = 1), Fixtures.container("b", sortOrder = 2))
        containerRepository.slotMap.value = listOf("b", "deleted", null)

        // When
        val vm = viewModel()

        // Then: the deleted one leaves a gap rather than shifting everything, and "a" goes on the end
        assertEquals(listOf("b", null, null, "a"), vm.slotIds())
    }

    @Test
    fun testMoveContainerToOccupiedSlotSwapsThem() = runTest {
        // Given
        containerRepository.containers.value = listOf(Fixtures.container("a"), Fixtures.container("b"), Fixtures.container("c"))
        containerRepository.slotMap.value = listOf("a", "b", "c")
        val vm = viewModel()

        // When
        vm.moveContainerToSlot(ContainerId("a"), targetSlot = 2)

        // Then
        assertEquals(listOf(listOf<String?>("c", "b", "a")), containerRepository.savedSlotMaps)
        assertEquals(listOf("c", "b", "a"), vm.slotIds())
    }

    @Test
    fun testMoveContainerPastTheEndLeavesEmptySlots() = runTest {
        // Given
        containerRepository.containers.value = listOf(Fixtures.container("a"), Fixtures.container("b"))
        containerRepository.slotMap.value = listOf("a", "b")
        val vm = viewModel()

        // When: dragged to the fifth shelf position
        vm.moveContainerToSlot(ContainerId("a"), targetSlot = 4)

        // Then
        assertEquals(listOf(null, "b", null, null, "a"), vm.slotIds())
    }

    @Test
    fun testMoveContainerToItsOwnSlotSavesNothing() = runTest {
        // Given
        containerRepository.containers.value = listOf(Fixtures.container("a"))
        val vm = viewModel()

        // When
        vm.moveContainerToSlot(ContainerId("a"), targetSlot = 0)

        // Then
        assertTrue(containerRepository.savedSlotMaps.isEmpty())
    }

    @Test
    fun testMoveUnknownContainerSavesNothing() = runTest {
        // Given
        containerRepository.containers.value = listOf(Fixtures.container("a"))
        val vm = viewModel()

        // When
        vm.moveContainerToSlot(ContainerId("deleted"), targetSlot = 3)

        // Then
        assertTrue(containerRepository.savedSlotMaps.isEmpty())
    }

    @Test
    fun testCreateContainerAddsIt() = runTest {
        // Given
        val vm = viewModel()

        // When
        vm.createContainer("Long Box 1", ContainerKind.LONG_BOX)

        // Then
        assertEquals(listOf("Long Box 1" to ContainerKind.LONG_BOX), containerRepository.createdContainers)
        assertEquals(listOf("Long Box 1"), vm.state.value.containers.map { it.name })
        assertFalse(vm.state.value.isLoading)
        assertNull(vm.state.value.message)
    }

    @Test
    fun testCreateContainerFailureShowsMessage() = runTest {
        // Given
        containerRepository.createContainerError = ApplicationError.Offline
        val vm = viewModel()

        // When
        vm.createContainer("Long Box 1", ContainerKind.LONG_BOX)

        // Then
        assertEquals(ApplicationError.Offline.toUiMessage(), vm.state.value.message)
        assertFalse(vm.state.value.isLoading, "A failed create must not leave the spinner running")
    }

    @Test
    fun testRenameContainer() = runTest {
        // Given
        containerRepository.containers.value = listOf(Fixtures.container("box", name = "Old Name"))
        val vm = viewModel()

        // When
        vm.renameContainer(ContainerId("box"), "New Name")

        // Then
        assertEquals(listOf(ContainerId("box") to "New Name"), containerRepository.renames)
        assertEquals("New Name", vm.state.value.containersById.getValue(ContainerId("box")).name)
        assertNull(vm.state.value.message)
    }

    @Test
    fun testRenameFailureShowsMessage() = runTest {
        // Given
        containerRepository.containers.value = listOf(Fixtures.container("box"))
        containerRepository.renameError = ApplicationError.NotFound
        val vm = viewModel()

        // When
        vm.renameContainer(ContainerId("box"), "New Name")

        // Then
        assertEquals(ApplicationError.NotFound.toUiMessage(), vm.state.value.message)
    }

    @Test
    fun testDeleteContainer() = runTest {
        // Given
        containerRepository.containers.value = listOf(Fixtures.container("a"), Fixtures.container("b"))
        val vm = viewModel()

        // When
        vm.deleteContainer(ContainerId("a"))

        // Then
        assertEquals(listOf(ContainerId("a")), containerRepository.deletedContainers)
        assertEquals(listOf("b"), vm.state.value.containers.map { it.id.value })
    }

    @Test
    fun testDeleteFailureShowsMessage() = runTest {
        // Given
        containerRepository.containers.value = listOf(Fixtures.container("a"))
        containerRepository.deleteError = ApplicationError.Offline
        val vm = viewModel()

        // When
        vm.deleteContainer(ContainerId("a"))

        // Then: still listed, and the user is told why
        assertEquals(listOf("a"), vm.state.value.containers.map { it.id.value })
        assertEquals(ApplicationError.Offline.toUiMessage(), vm.state.value.message)
    }

    @Test
    fun testUpdateLabel() = runTest {
        // Given
        containerRepository.containers.value = listOf(Fixtures.container("box", kind = ContainerKind.LONG_BOX))
        val vm = viewModel()
        val label = ContainerLabel(ContainerLabelLogo.BATMAN, "BATMAN", ContainerLabelTextPosition.ABOVE, showInQr = true)

        // When
        vm.updateLabel(ContainerId("box"), label)

        // Then
        assertEquals(listOf<Pair<ContainerId, ContainerLabel?>>(ContainerId("box") to label), containerRepository.labelUpdates)
        assertEquals(label, vm.state.value.containersById.getValue(ContainerId("box")).label)
    }

    @Test
    fun testUpdateLabelFailureShowsMessage() = runTest {
        // Given
        containerRepository.containers.value = listOf(Fixtures.container("box"))
        containerRepository.labelError = ApplicationError.Offline
        val vm = viewModel()

        // When: clearing the label
        vm.updateLabel(ContainerId("box"), null)

        // Then
        assertEquals(ApplicationError.Offline.toUiMessage(), vm.state.value.message)
    }

    @Test
    fun testDismissMessage() = runTest {
        // Given
        containerRepository.createContainerError = ApplicationError.Offline
        val vm = viewModel()
        vm.createContainer("Long Box 1", ContainerKind.LONG_BOX)

        // When
        vm.dismissMessage()

        // Then
        assertNull(vm.state.value.message)
    }

    @Test
    fun testSearchFindsTheContainersWithMatches() = runTest {
        // Given: a DC comic in one box, an Image comic in another (FEAT-35)
        val dcBox = ContainerId("dc")
        val imageBox = ContainerId("image")
        comicBookCollectionRepository.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("1"), Fixtures.comicBook(1, Fixtures.dcComicBookPublisher), containerId = dcBox),
            Fixtures.comicBookCollectionEntry(
                ComicBookCollectionEntryId("2"),
                Fixtures.comicBook(2, Fixtures.imageComicsComicBookPublisher),
                containerId = imageBox,
            ),
        )
        val vm = viewModel()

        // When
        vm.setSearch("publisher IS DC Comics")

        // Then: the DC box stays bright, the Image box dims
        val search = vm.state.value.search
        assertEquals(1, search.result?.matchCount)
        assertTrue(search.highlights(dcBox))
        assertFalse(search.highlights(imageBox))
        assertEquals(1, search.matchesIn(dcBox))
    }

    @Test
    fun testSearchFindsComicsByTheUsersArcAlias() = runTest {
        // Given: the user calls Knightfall "Bane Saga" (FEAT-46)
        val box = ContainerId("dc")
        val knightfall = StoryArcRef(StoryArcId(42), "Knightfall")
        comicBookCollectionRepository.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(
                ComicBookCollectionEntryId("1"),
                Fixtures.comicBook(1, Fixtures.dcComicBookPublisher).copy(storyArcs = listOf(knightfall)),
                containerId = box,
            ),
        )
        val aliases = StoryArcAliases.of(listOf(UserStoryArc(UserStoryArcId("k"), "Knightfall", catalogId = knightfall.id, alias = "Bane Saga")))
        val vm = ContainerViewModel(containerRepository, comicBookCollectionRepository.entries, flowOf(aliases))
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }

        // When
        vm.setSearch("arc is \"bane saga\"")

        // Then
        assertEquals(1, vm.state.value.search.result?.matchCount)
        assertTrue(vm.state.value.search.highlights(box))
    }

    @Test
    fun testNoSearchHighlightsEverything() = runTest {
        // Given
        val vm = viewModel()

        // When
        vm.setSearch("")

        // Then
        assertNull(vm.state.value.search.result)
        assertTrue(vm.state.value.search.highlights(ContainerId("any")))
    }

    @Test
    fun testAScanFillsTheSearchWithItsBarcode() = runTest {
        // Given
        val vm = viewModel()

        // When
        vm.searchForBarcode("759606095582", "00111")

        // Then
        assertEquals("barcode = 75960609558200111", vm.state.value.search.text)
        assertEquals("barcode = 75960609558200111", vm.currentSearchText)
    }
}
