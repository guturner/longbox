package com.guturner.longbox.presentation.scanning.views

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.scanning.usecases.CheckComicBookOwnershipUseCase
import com.guturner.longbox.domain.scanning.usecases.QueueComicBookScanUseCase
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.usecases.CheckContainerRoomUseCase
import com.guturner.longbox.presentation.FakeComicBookCollectionRepository
import com.guturner.longbox.presentation.FakeContainerRepository
import com.guturner.longbox.presentation.Fixtures
import com.guturner.longbox.presentation.common.UiMessage
import com.guturner.longbox.presentation.common.toUiMessage
import com.guturner.longbox.presentation.scanning.constants.ScanMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ScanViewModelTest {

    private var now = 0L
    private val repo = FakeComicBookCollectionRepository()
    private val containerRepository = FakeContainerRepository(repo)
    private lateinit var viewModel: ScanViewModel

    private val ownedComicBook = Fixtures.comicBook(1, Fixtures.dcComicBookPublisher)

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        viewModel = newViewModel()
    }

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun newViewModel(
        initialMode: ScanMode = ScanMode.ADD,
        initialContainerId: ContainerId? = null,
    ) = ScanViewModel(
        QueueComicBookScanUseCase(repo),
        CheckComicBookOwnershipUseCase(repo),
        nowMillis = { now },
        initialMode = initialMode,
        containerRepository = containerRepository,
        initialContainerId = initialContainerId,
        checkContainerRoomUseCase = CheckContainerRoomUseCase(repo, containerRepository),
    )

    /** Selects a short box (150 comics) holding [count] comics. */
    private fun givenShortBoxHolding(count: Int) {
        containerRepository.containers.value = listOf(Fixtures.container("box", kind = ContainerKind.SHORT_BOX, name = "Short Box 1", entryCount = count))
        repo.entries.value = Fixtures.entriesIn(ContainerId("box"), count)
        viewModel.selectContainer(ContainerId("box"))
    }

    @Test
    fun testCameraRepeatsAreIgnoredWithinWindow() {
        // Given / When
        assertTrue(viewModel.onDetected("759606095582", "00111")) // accepted; added to sessionCodes
        now += 500
        assertFalse(viewModel.onDetected("759606095582", "00111")) // rejected: within repeat window
        now += 5_000
        // Session de-dup keeps this blocked even after the window expires (ADD mode).
        // The user must close and reopen the scanner to scan the same code again.
        assertFalse(viewModel.onDetected("759606095582", "00111"))

        // Then: only one successful scan
        assertEquals(1, repo.queuedBarcodes.size)
        assertEquals(1, viewModel.state.value.sessionCount)
    }

    @Test
    fun testInvalidScanShowsErrorAndCanBeRetriedImmediately() {
        viewModel.onDetected("759606095583", "00111")

        val feedback = viewModel.state.value.recent.first()
        assertTrue(feedback.message.isError)
        assertTrue(viewModel.onDetected("759606095583", "00111"))
        assertTrue(repo.queuedBarcodes.isEmpty())
    }

    @Test
    fun testAddAtHomeSaysItIsLookingItUp() {
        // Given: on the home network, so scans go straight to the server
        repo.queueOnDevice = false

        // When
        viewModel.onDetected("759606095582", "00111")

        // Then
        val feedback = viewModel.state.value.recent.single()
        assertEquals("75960609558200111", feedback.code)
        assertEquals(UiMessage("Added 759606095582 00111 — looking it up…", isError = false), feedback.message)
    }

    @Test
    fun testAddFailureShowsErrorAndCanBeRetriedImmediately() {
        // Given: the outbox write fails
        repo.queueError = ApplicationError.Unexpected("disk full")

        // When
        viewModel.onDetected("759606095582", "00111")

        // Then: the error is shown, nothing counts as scanned, and the camera can try again at once
        assertEquals(ApplicationError.Unexpected("disk full").toUiMessage(), viewModel.state.value.recent.single().message)
        assertEquals(0, viewModel.state.value.sessionCount)
        repo.queueError = null
        assertTrue(viewModel.onDetected("759606095582", "00111"))
        assertEquals(listOf("75960609558200111"), repo.queuedBarcodes)
    }

    @Test
    fun testRecentFeedbackKeepsTheLatestTwenty() {
        // Given / When: a box-scanning session of 25 different comics
        for (issue in 1..25) {
            viewModel.onDetected("759606095582", "${issue.toString().padStart(3, '0')}11")
        }

        // Then: newest first, capped so the list under the viewfinder stays short
        val recent = viewModel.state.value.recent
        assertEquals(20, recent.size)
        assertEquals("75960609558202511", recent.first().code)
        assertEquals(25, viewModel.state.value.sessionCount)
    }

    @Test
    fun testOldestStackIsPreselected() {
        // Given / When: containers arrive from the cache
        containerRepository.containers.value = listOf(
            Fixtures.container("box", kind = ContainerKind.LONG_BOX, createdAtEpochMillis = 1),
            Fixtures.container("new-stack", createdAtEpochMillis = 30),
            Fixtures.container("old-stack", createdAtEpochMillis = 10),
        )

        // Then: scans land on the stack being built, never a box by default
        assertEquals(ContainerId("old-stack"), viewModel.state.value.selectedContainerId)
        assertEquals(3, viewModel.state.value.containers.size)
    }

    @Test
    fun testInitialContainerIsPreselectedWhenItExists() {
        // Given: "Scan" tapped while browsing a box
        containerRepository.containers.value = listOf(
            Fixtures.container("stack", createdAtEpochMillis = 1),
            Fixtures.container("box", kind = ContainerKind.SHORT_BOX, createdAtEpochMillis = 2),
        )

        // When
        val vm = newViewModel(initialContainerId = ContainerId("box"))

        // Then
        assertEquals(ContainerId("box"), vm.state.value.selectedContainerId)
    }

    @Test
    fun testMissingInitialContainerFallsBackToOldestStack() {
        // Given: the box was deleted on another device
        containerRepository.containers.value = listOf(Fixtures.container("stack"))

        // When
        val vm = newViewModel(initialContainerId = ContainerId("deleted-box"))

        // Then
        assertEquals(ContainerId("stack"), vm.state.value.selectedContainerId)
    }

    @Test
    fun testNoStacksMeansNoPreselection() {
        // Given / When: only boxes exist
        containerRepository.containers.value = listOf(Fixtures.container("box", kind = ContainerKind.LONG_BOX))

        // Then: scans land unsorted rather than in a box the user didn't pick
        assertNull(viewModel.state.value.selectedContainerId)
    }

    @Test
    fun testUserChoiceSurvivesContainerUpdates() {
        // Given: the user picked a box
        containerRepository.containers.value = listOf(Fixtures.container("stack"), Fixtures.container("box", kind = ContainerKind.LONG_BOX))
        viewModel.selectContainer(ContainerId("box"))

        // When: the container list refreshes (e.g. a count changed)
        containerRepository.containers.value = containerRepository.containers.value + Fixtures.container("another-stack")

        // Then
        assertEquals(ContainerId("box"), viewModel.state.value.selectedContainerId)
    }

    @Test
    fun testNoContainerChoiceSurvivesContainerUpdates() {
        // Given: the user deliberately chose to scan unsorted
        containerRepository.containers.value = listOf(Fixtures.container("stack"))
        viewModel.selectContainer(null)

        // When: the container list refreshes in the background
        containerRepository.containers.value = containerRepository.containers.value + Fixtures.container("another-stack")

        // Then: still unsorted, not quietly switched back to the oldest stack
        assertNull(viewModel.state.value.selectedContainerId)
        viewModel.onDetected("759606095582", "00111")
        assertEquals(listOf<ContainerId?>(null), repo.queuedTargetContainerIds)
    }

    @Test
    fun testAutomaticChoiceWaitsForContainersToLoad() {
        // Given: the scanner opened before the container cache loaded
        assertNull(viewModel.state.value.selectedContainerId)

        // When
        containerRepository.containers.value = listOf(Fixtures.container("stack"))

        // Then: an empty first load doesn't count as a choice
        assertEquals(ContainerId("stack"), viewModel.state.value.selectedContainerId)
    }

    @Test
    fun testScanIsQueuedIntoSelectedContainer() {
        // Given
        containerRepository.containers.value = listOf(Fixtures.container("stack"))

        // When
        viewModel.onDetected("759606095582", "00111")

        // Then
        assertEquals(listOf<ContainerId?>(ContainerId("stack")), repo.queuedTargetContainerIds)
    }

    @Test
    fun testClearingSelectionQueuesUnsorted() {
        // Given
        containerRepository.containers.value = listOf(Fixtures.container("stack"))
        viewModel.selectContainer(null)

        // When
        viewModel.onDetected("759606095582", "00111")

        // Then
        assertEquals(listOf<ContainerId?>(null), repo.queuedTargetContainerIds)
    }

    @Test
    fun testOwnedComicAsksBeforeAddingAnotherCopy() {
        // Given: two copies already in the library
        repo.entries.value = listOf(Fixtures.comicBookCollectionEntry(OWNED, ownedComicBook, copyCount = 2))

        // When
        val accepted = viewModel.onDetected("759606095582", "00111")

        // Then: nothing queued yet — the user is asked
        assertTrue(accepted)
        assertTrue(repo.queuedBarcodes.isEmpty())
        val pending = assertNotNull(viewModel.state.value.duplicatePending)
        assertEquals("Series 1 (2024) #1", pending.displayTitle)
        assertEquals(2, pending.copyCount)
        assertNull(pending.moveComicBookCollectionEntryId, "No container selected, so there's nothing to move it to")
    }

    @Test
    fun testUnresolvedOwnedComicIsTitledByItsBarcode() {
        // Given: owned, but the catalog lookup hasn't resolved yet
        repo.entries.value = listOf(Fixtures.comicBookCollectionEntry(OWNED))

        // When
        viewModel.onDetected("759606095582", "00111")

        // Then
        assertEquals("759606095582 00111", viewModel.state.value.duplicatePending?.displayTitle)
    }

    @Test
    fun testConfirmAddCopyQueuesAnotherCopy() {
        // Given
        repo.entries.value = listOf(Fixtures.comicBookCollectionEntry(OWNED, ownedComicBook))
        viewModel.onDetected("759606095582", "00111")

        // When
        viewModel.confirmAddCopy()

        // Then
        assertNull(viewModel.state.value.duplicatePending)
        assertEquals(listOf("75960609558200111"), repo.queuedBarcodes)
        assertEquals(1, viewModel.state.value.sessionCount)
        assertEquals(UiMessage("Added another copy — saved on this device until you're home", isError = false), viewModel.state.value.recent.single().message)
    }

    @Test
    fun testConfirmAddCopyFailureShowsError() {
        // Given
        repo.entries.value = listOf(Fixtures.comicBookCollectionEntry(OWNED, ownedComicBook))
        viewModel.onDetected("759606095582", "00111")
        repo.queueError = ApplicationError.Offline

        // When
        viewModel.confirmAddCopy()

        // Then
        assertEquals(ApplicationError.Offline.toUiMessage(), viewModel.state.value.recent.single().message)
        assertEquals(0, viewModel.state.value.sessionCount)
    }

    @Test
    fun testConfirmAddCopyWithoutPendingDuplicateDoesNothing() {
        // When
        viewModel.confirmAddCopy()

        // Then
        assertTrue(repo.queuedBarcodes.isEmpty())
    }

    @Test
    fun testDismissDuplicateAddsNothing() {
        // Given
        repo.entries.value = listOf(Fixtures.comicBookCollectionEntry(OWNED, ownedComicBook))
        viewModel.onDetected("759606095582", "00111")

        // When
        viewModel.dismissDuplicate()

        // Then
        assertNull(viewModel.state.value.duplicatePending)
        assertTrue(repo.queuedBarcodes.isEmpty())
    }

    @Test
    fun testOwnedCopyElsewhereIsOfferedAsAMove() {
        // Given: sorting a pile into a box; this copy is still in the unsorted stack
        containerRepository.containers.value = listOf(Fixtures.container("box", kind = ContainerKind.LONG_BOX, name = "Long Box 1"))
        viewModel.selectContainer(ContainerId("box"))
        repo.entries.value = listOf(Fixtures.comicBookCollectionEntry(OWNED, ownedComicBook))

        // When
        viewModel.onDetected("759606095582", "00111")

        // Then: offer to move it rather than count a second copy
        val pending = assertNotNull(viewModel.state.value.duplicatePending)
        assertEquals(OWNED, pending.moveComicBookCollectionEntryId)
        assertEquals("Long Box 1", pending.moveContainerName)
    }

    @Test
    fun testCopyAlreadyInTargetContainerIsNotOfferedAsAMove() {
        // Given: the only copy is already in the selected box
        containerRepository.containers.value = listOf(Fixtures.container("box", kind = ContainerKind.LONG_BOX))
        viewModel.selectContainer(ContainerId("box"))
        repo.entries.value = listOf(Fixtures.comicBookCollectionEntry(OWNED, ownedComicBook, containerId = ContainerId("box")))

        // When
        viewModel.onDetected("759606095582", "00111")

        // Then
        assertNull(viewModel.state.value.duplicatePending?.moveComicBookCollectionEntryId)
    }

    @Test
    fun testConfirmMoveToContainerMovesTheExistingCopy() = runTest {
        // Given
        containerRepository.containers.value = listOf(Fixtures.container("box", kind = ContainerKind.LONG_BOX))
        viewModel.selectContainer(ContainerId("box"))
        repo.entries.value = listOf(Fixtures.comicBookCollectionEntry(OWNED, ownedComicBook))
        viewModel.onDetected("759606095582", "00111")

        // When
        viewModel.confirmMoveToContainer()

        // Then: moved, counted as handled, and no extra copy queued
        repo.refreshComicBookCollection()
        assertEquals(ContainerId("box"), repo.containerOf(OWNED))
        assertNull(viewModel.state.value.duplicatePending)
        assertEquals(1, viewModel.state.value.sessionCount)
        assertTrue(repo.queuedBarcodes.isEmpty())
    }

    @Test
    fun testConfirmMoveWithoutMovableCopyDoesNothing() {
        // Given: a duplicate prompt with no move offered
        repo.entries.value = listOf(Fixtures.comicBookCollectionEntry(OWNED, ownedComicBook))
        viewModel.onDetected("759606095582", "00111")

        // When
        viewModel.confirmMoveToContainer()

        // Then: the prompt stays up for the user to choose
        assertNotNull(viewModel.state.value.duplicatePending)
    }

    @Test
    fun testCheckModeIsNotSessionDeduped() {
        // After adding a comic in ADD mode, switching to CHECK mode and re-scanning it should
        // still produce a fresh ownership result (not be silently blocked by sessionCodes).
        viewModel.onDetected("759606095582", "00111") // ADD → added, in sessionCodes
        now += 5_000 // advance past the repeat window
        viewModel.setMode(ScanMode.CHECK)
        assertTrue(viewModel.onDetected("759606095582", "00111")) // CHECK → allowed, not de-duped
    }

    @Test
    fun testCheckOwnedComicShowsCopyCount() {
        // Given
        repo.entries.value = listOf(Fixtures.comicBookCollectionEntry(OWNED, ownedComicBook, copyCount = 3))
        val vm = newViewModel(initialMode = ScanMode.CHECK)

        // When
        vm.onDetected("759606095582", "00111")

        // Then
        val card = assertNotNull(vm.state.value.ownership)
        assertEquals("You own this", card.title)
        assertEquals("Series 1 (2024) #1 · 3 copies", card.detail)
        assertTrue(card.owned)
        assertNull(card.barcode, "Nothing to add when you already own it")
    }

    @Test
    fun testCheckNewsstandCodeAlreadyOwnedMayBeAnotherYear() {
        // Given: a February Conan the Barbarian in the collection (FIX-101)
        repo.entries.value = listOf(Fixtures.comicBookCollectionEntry(OWNED, ownedComicBook, scannedBarcode = "07148602498902"))
        val vm = newViewModel(initialMode = ScanMode.CHECK)

        // When: a February Conan is checked in a shop
        vm.onDetected("071486024989", "02")

        // Then: not "you own this", since the code repeats every year, and it can still be bought
        val card = assertNotNull(vm.state.value.ownership)
        assertEquals("You may own this", card.title)
        assertEquals(
            "You have Series 1 (2024) #1 with this barcode. Newsstand barcodes repeat every year, so check the cover date.",
            card.detail,
        )
        assertFalse(card.owned)
        assertEquals("07148602498902", card.barcode?.fullBarcode)
    }

    @Test
    fun testAddNewsstandCodeAlreadyOwnedAddsWithoutAskingAboutACopy() {
        // Given (FIX-101)
        repo.entries.value = listOf(Fixtures.comicBookCollectionEntry(OWNED, ownedComicBook, scannedBarcode = "07148602498902"))
        val vm = newViewModel(initialMode = ScanMode.ADD)

        // When
        vm.onDetected("071486024989", "02")

        // Then: another year's issue isn't another copy, so it's queued as its own comic
        assertNull(vm.state.value.duplicatePending)
        assertEquals(1, vm.state.value.sessionCount)
    }

    @Test
    fun testCheckSingleOwnedCopyOmitsCount() {
        // Given
        repo.entries.value = listOf(Fixtures.comicBookCollectionEntry(OWNED, ownedComicBook))
        val vm = newViewModel(initialMode = ScanMode.CHECK)

        // When
        vm.onDetected("759606095582", "00111")

        // Then
        assertEquals("Series 1 (2024) #1", vm.state.value.ownership?.detail)
    }

    @Test
    fun testCheckDifferentCoverOfOwnedIssue() {
        // Given: Cover A of issue 1 is owned
        repo.entries.value = listOf(Fixtures.comicBookCollectionEntry(OWNED, ownedComicBook))
        val vm = newViewModel(initialMode = ScanMode.CHECK)

        // When: holding the Cover B variant of the same issue
        vm.onDetected("759606095582", "00121")

        // Then: not owned, but the user is told they have the issue, and can still buy this cover
        val card = assertNotNull(vm.state.value.ownership)
        assertEquals("You own a different cover", card.title)
        assertEquals("You have Series 1 (2024) #1, but not this cover/printing (cover 2, printing 1).", card.detail)
        assertFalse(card.owned)
        assertEquals("75960609558200121", card.barcode?.fullBarcode)
    }

    @Test
    fun testCheckNotOwnedDescribesTheIssue() {
        // Given
        val vm = newViewModel(initialMode = ScanMode.CHECK)

        // When
        vm.onDetected("759606095582", "00521")

        // Then: the add-on alone says which issue and cover it is
        val card = assertNotNull(vm.state.value.ownership)
        assertEquals("Not in your library", card.title)
        assertEquals("Issue #5 · cover 2", card.detail)
    }

    @Test
    fun testCheckNotOwnedWithoutAddOnShowsTheCode() {
        // Given
        val vm = newViewModel(initialMode = ScanMode.CHECK)

        // When: an older book with no add-on
        vm.onDetected("759606095582", null)

        // Then
        assertEquals("759606095582", vm.state.value.ownership?.detail)
    }

    @Test
    fun testCheckUnreadableBarcodeCanBeRetriedImmediately() {
        // Given
        val vm = newViewModel(initialMode = ScanMode.CHECK)

        // When
        vm.onDetected("759606095583", "00111")

        // Then
        val card = assertNotNull(vm.state.value.ownership)
        assertEquals("Couldn't read that", card.title)
        assertTrue(vm.onDetected("759606095583", "00111"), "A misread must not block the next attempt")
    }

    @Test
    fun testSwitchingModeClearsOwnershipCard() {
        // Given
        val vm = newViewModel(initialMode = ScanMode.CHECK)
        vm.onDetected("759606095582", "00111")
        assertNotNull(vm.state.value.ownership)

        // When
        vm.setMode(ScanMode.ADD)

        // Then
        assertEquals(ScanMode.ADD, vm.state.value.mode)
        assertNull(vm.state.value.ownership)
    }

    @Test
    fun testShopFlowCheckThenBuyWhileRoaming() {
        // Given: in a shop, checking a comic on the shelf
        viewModel.setMode(ScanMode.CHECK)
        viewModel.onDetected("759606095582", "00211")
        assertEquals("Not in your library", viewModel.state.value.ownership?.title)
        assertTrue(repo.queuedBarcodes.isEmpty()) // checking never adds

        // When: decide to buy it
        viewModel.addCheckedComic()

        // Then: queued on the device, and a re-check now says it's owned
        assertEquals(listOf("75960609558200211"), repo.queuedBarcodes)
        assertTrue(viewModel.state.value.recent.first().message.text.contains("saved on this device"))
        assertEquals("Added to your library", viewModel.state.value.ownership?.title)
        now += 10_000
        viewModel.onDetected("759606095582", "00211")
        assertEquals("You own this", viewModel.state.value.ownership?.title)
    }

    @Test
    fun testAddCheckedComicWithoutCheckResultDoesNothing() {
        // When
        viewModel.addCheckedComic()

        // Then
        assertTrue(repo.queuedBarcodes.isEmpty())
    }

    @Test
    fun testScanIntoAFullBoxIsRefused() {
        // Given
        givenShortBoxHolding(150)

        // When
        viewModel.onDetected("759606095582", "00111")

        // Then: nothing queued, and the user is told to pick another container
        assertTrue(repo.queuedBarcodes.isEmpty())
        assertEquals(0, viewModel.state.value.sessionCount)
        val message = viewModel.state.value.recent.first().message
        assertTrue(message.isError)
        assertEquals("Short Box 1 is full (150 comics). Pick another container.", message.text)
    }

    @Test
    fun testScanFillsTheLastSlotThenTheBoxIsFull() {
        // Given: one slot left
        givenShortBoxHolding(149)

        // When: two different comics
        viewModel.onDetected("759606095582", "00111")
        viewModel.onDetected("759606095582", "00211")

        // Then: the first fills the box; the second is refused
        assertEquals(listOf("75960609558200111"), repo.queuedBarcodes)
        assertEquals(1, viewModel.state.value.sessionCount)
        assertTrue(viewModel.state.value.recent.first().message.text.contains("is full"))
    }

    @Test
    fun testConfirmMoveIntoAFullBoxIsRefused() = runTest {
        // Given: the copy is unsorted, and the box is full
        givenShortBoxHolding(150)
        repo.entries.value += Fixtures.comicBookCollectionEntry(OWNED, ownedComicBook)
        viewModel.onDetected("759606095582", "00111")

        // When
        viewModel.confirmMoveToContainer()

        // Then
        repo.refreshComicBookCollection()
        assertNull(repo.containerOf(OWNED))
        assertNull(viewModel.state.value.duplicatePending)
        assertEquals(0, viewModel.state.value.sessionCount)
        assertEquals("Short Box 1 is full (150 comics). Pick another container.", viewModel.state.value.recent.first().message.text)
    }

    @Test
    fun testConfirmMoveFailureShowsWhy() {
        // Given
        givenShortBoxHolding(10)
        repo.entries.value += Fixtures.comicBookCollectionEntry(OWNED, ownedComicBook)
        containerRepository.failingMoves = setOf(OWNED)
        containerRepository.failingMoveError = ApplicationError.InvalidInput("Short Box 1 is full.")
        viewModel.onDetected("759606095582", "00111")

        // When
        viewModel.confirmMoveToContainer()

        // Then
        assertEquals(UiMessage("Short Box 1 is full."), viewModel.state.value.recent.first().message)
    }

    @Test
    fun testBuyingIntoAFullBoxIsNotAdded() {
        // Given: checked in a shop, scanning into a full box
        givenShortBoxHolding(150)
        viewModel.setMode(ScanMode.CHECK)
        viewModel.onDetected("759606095582", "00211")

        // When
        viewModel.addCheckedComic()

        // Then: the card says why, and keeps the comic so it can go somewhere else
        assertTrue(repo.queuedBarcodes.isEmpty())
        val card = assertNotNull(viewModel.state.value.ownership)
        assertEquals("Not added", card.title)
        assertEquals("Short Box 1 is full (150 comics). Pick another container.", card.detail)
        assertNotNull(card.barcode)
    }

    private companion object {
        val OWNED = ComicBookCollectionEntryId("owned")
    }

    @Test
    fun testAMainCodeAloneIsCheckedAddedAgainAndMovedLikeAnyOther() = runTest {
        // Given: an older comic, with no add-on, on the stack
        givenShortBoxHolding(0)
        val old = Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("old"), comicBook = null).copy(scannedBarcode = "759606095582")
        repo.entries.value = listOf(old)

        // When
        viewModel.onDetected("759606095582", null)
        assertEquals("759606095582", viewModel.state.value.duplicatePending?.displayTitle)
        viewModel.confirmMoveToContainer()

        // Then
        repo.refreshComicBookCollection()
        assertEquals(ContainerId("box"), repo.containerOf(old.id))

        // When
        now += 60_000
        viewModel.onDetected("759606095582", null)
        viewModel.confirmAddCopy()

        // Then
        assertTrue("Added another copy" in viewModel.state.value.recent.first().message.text)
    }

    @Test
    fun testADifferentCoverOfAScanNotLookedUpYetIsNamedByItsNumber() {
        // Given
        repo.entries.value =
            listOf(Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("e"), comicBook = null).copy(scannedBarcode = "75960609558200111"))
        viewModel.setMode(ScanMode.CHECK)

        // When
        viewModel.onDetected("759606095582", "00121")

        // Then
        val card = viewModel.state.value.ownership
        assertEquals("You own a different cover", card?.title)
        assertTrue("issue #1" in card?.detail.orEmpty())
    }
}
