package com.guturner.longbox.presentation.scanning.views

import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.collecting.usecases.AddComicBookToCollectionUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.usecases.CheckContainerRoomUseCase
import com.guturner.longbox.presentation.FakeComicBookCatalogSearchRepository
import com.guturner.longbox.presentation.FakeComicBookCollectionAddRepository
import com.guturner.longbox.presentation.Fixtures
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.UiMessage
import com.guturner.longbox.presentation.common.toUiMessage
import com.guturner.longbox.presentation.scanning.constants.ScanMode
import com.guturner.longbox.testing.FakeComicBookCollectionRepository
import com.guturner.longbox.testing.FakeContainerRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
class ManualCatalogLookupViewModelTest {

    private val dc = Fixtures.dcComicBookPublisher
    private val image = Fixtures.imageComicsComicBookPublisher
    private val batman1940 = ComicBookSeriesSummary(ComicBookSeriesId(500), "Batman (1940)", dc, yearBegan = 1940)
    private val batman2016 = ComicBookSeriesSummary(ComicBookSeriesId(501), "Batman (2016)", dc, yearBegan = 2016)
    private val notBatman = ComicBookSeriesSummary(ComicBookSeriesId(600), "Not Batman (1999)", image, yearBegan = 1999)

    /** Batman #1, from long before barcodes. */
    private val issue = Fixtures.comicBook(42, dc)

    private val search = FakeComicBookCatalogSearchRepository().apply {
        publishers += listOf(dc, image)
        series += listOf(batman1940, batman2016, notBatman)
        issues[batman1940.id to "1"] = listOf(issue)
    }
    private val collection = FakeComicBookCollectionRepository()
    private val containers = FakeContainerRepository()
    private val adds = FakeComicBookCollectionAddRepository()

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(target: ContainerId? = null) = ManualCatalogLookupViewModel(
        search,
        collection,
        AddComicBookToCollectionUseCase(adds),
        CheckContainerRoomUseCase(collection, containers),
        target,
        searchDebounceMillis = 0,
    )

    private fun givenBox(): ContainerId {
        val box = Fixtures.container("box", kind = ContainerKind.SHORT_BOX)
        containers.containers.value = listOf(box)
        return box.id
    }

    private fun ManualCatalogLookupViewModel.findBatman() = apply {
        updateTitle("batman")
        selectSeries(batman1940)
        updateIssueNumber(" 1 ")
        findIssues()
    }

    private fun owned(
        scannedBarcode: String?,
        copyCount: Int = 1,
    ) = Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("e-$scannedBarcode"), issue, scannedBarcode = scannedBarcode, copyCount = copyCount)

    @Test
    fun testAPublisherNarrowsTheTitles() = runTest {
        // Given
        val vm = viewModel()

        // When
        vm.updatePublisher("comics")

        // Then
        assertEquals(Loadable.Ready(listOf(dc, image)), vm.state.value.publishers)

        // When
        vm.selectPublisher(dc)
        vm.updateTitle("batman")

        // Then: its titles only, and the publishers put away
        assertEquals(Loadable.Ready(listOf(batman1940, batman2016)), vm.state.value.series)
        assertEquals("DC Comics", vm.state.value.publisherQuery)
        assertEquals(Loadable.Ready(emptyList()), vm.state.value.publishers)
    }

    @Test
    fun testAPublisherTypedInFullIsPicked() = runTest {
        // Given
        val vm = viewModel()
        vm.updateTitle("batman")

        // When
        vm.updatePublisher("image comics")

        // Then: and the title already typed is looked for among its own
        assertEquals(image, vm.state.value.selectedPublisher)
        assertEquals(Loadable.Ready(listOf(notBatman)), vm.state.value.series)

        // When: changed again
        vm.updatePublisher("image comic")

        // Then: every publisher's titles
        assertNull(vm.state.value.selectedPublisher)
        assertEquals(Loadable.Ready(listOf(batman1940, batman2016, notBatman)), vm.state.value.series)
    }

    @Test
    fun testAnotherPublisherLetsGoOfTheSeriesPicked() = runTest {
        // Given
        val vm = viewModel()
        vm.selectSeries(batman1940)

        // When / Then: its own publisher keeps it
        vm.selectPublisher(dc)
        assertEquals(batman1940, vm.state.value.selectedSeries)

        // When / Then
        vm.selectPublisher(image)
        assertNull(vm.state.value.selectedSeries)
    }

    @Test
    fun testFindNeedsASeriesAndANumberButNoPublisher() = runTest {
        // Given
        val vm = viewModel()
        assertFalse(vm.state.value.canFind)

        // When / Then: typed isn't picked
        vm.updateTitle("batman")
        vm.updateIssueNumber("1")
        vm.findIssues()
        assertFalse(vm.state.value.canFind)
        assertTrue(search.issueQueries.isEmpty())

        // When / Then
        vm.findBatman()
        assertEquals(listOf(batman1940.id to "1"), search.issueQueries)
        assertEquals(Loadable.Ready(listOf(issue)), vm.state.value.issues)

        // When / Then: another title is another search
        vm.updateTitle("batman b")
        assertNull(vm.state.value.issues)
        assertFalse(vm.state.value.canFind)
    }

    @Test
    fun testOneLetterIsntSearchedFor() = runTest {
        // When
        val vm = viewModel()
        vm.updatePublisher("d")
        vm.updateTitle(" b ")

        // Then
        assertTrue(search.publisherQueries.isEmpty())
        assertTrue(search.seriesQueries.isEmpty())
    }

    @Test
    fun testTheIssueChosenIsAddedToTheContainerAndTheNextCanBeTyped() = runTest {
        // Given
        val box = givenBox()
        val vm = viewModel(box).findBatman()

        // When
        vm.choose(issue, ScanMode.ADD)

        // Then
        assertEquals(listOf<Pair<ComicBookId, ContainerId?>>(issue.id to box), adds.added)
        val state = vm.state.value
        assertEquals(UiMessage("Added ${issue.displayTitle}", isError = false), state.message)
        assertEquals(batman1940, state.selectedSeries)
        assertEquals("", state.issueNumber)
        assertNull(state.issues)
    }

    @Test
    fun testAComicAlreadyInTheLibraryIsAskedAbout() = runTest {
        // Given: one scanned, and two copies added without a barcode
        collection.entries.value = listOf(owned("75960609558200111"), owned(null, copyCount = 2))
        val vm = viewModel().findBatman()

        // When / Then
        vm.choose(issue, ScanMode.ADD)
        assertEquals(3, vm.state.value.duplicatePending?.copyCount)
        vm.dismissDuplicate()
        assertNull(vm.state.value.duplicatePending)
        assertTrue(adds.added.isEmpty())

        // When / Then
        vm.choose(issue, ScanMode.ADD)
        vm.confirmAddCopy()
        assertEquals(1, adds.added.size)
        assertNull(vm.state.value.duplicatePending)
    }

    @Test
    fun testCheckingSaysWhetherItsOwnedAndCanAddIt() = runTest {
        // Given
        val vm = viewModel().findBatman()

        // When / Then
        vm.choose(issue, ScanMode.CHECK)
        assertEquals(0, vm.state.value.ownership?.copyCount)
        assertTrue(adds.added.isEmpty())

        // When / Then: bought
        vm.addCheckedComic()
        assertEquals(1, adds.added.size)
        assertTrue(vm.state.value.ownership?.isJustAdded == true)

        // When / Then
        vm.clearAnswer()
        assertNull(vm.state.value.ownership)
        collection.entries.value = listOf(owned(null, copyCount = 2))
        vm.choose(issue, ScanMode.CHECK)
        assertEquals(2, vm.state.value.ownership?.copyCount)
    }

    @Test
    fun testAFullBoxTakesNoNewComicButAnotherCopyOfOneAddedBefore() = runTest {
        // Given
        val box = givenBox()
        collection.entries.value = Fixtures.entriesIn(box, ContainerKind.SHORT_BOX.capacity!!)
        val vm = viewModel(box).findBatman()

        // When / Then: kept on screen, to say why
        vm.choose(issue, ScanMode.ADD)
        assertTrue(adds.added.isEmpty())
        assertTrue(vm.state.value.message?.isError == true)
        assertEquals("1", vm.state.value.issueNumber.trim())

        // When / Then
        collection.entries.value += owned(null)
        vm.choose(issue, ScanMode.ADD)
        vm.confirmAddCopy()
        assertEquals(1, adds.added.size)
    }

    @Test
    fun testFailuresAreShown() = runTest {
        // Given
        search.searchError = ApplicationError.Offline
        val vm = viewModel()
        val offline = ApplicationError.Offline.toUiMessage()

        // When / Then: searching
        vm.updatePublisher("dc")
        vm.findBatman()
        assertEquals(Loadable.Failed(offline), vm.state.value.publishers)
        assertEquals(Loadable.Failed(offline), vm.state.value.issues)
        vm.updateTitle("batman")
        assertEquals(Loadable.Failed(offline), vm.state.value.series)

        // When / Then: adding
        adds.error = ApplicationError.Offline
        vm.choose(issue, ScanMode.CHECK)
        vm.addCheckedComic()
        assertEquals(offline, vm.state.value.message)
        assertEquals(0, vm.state.value.ownership?.copyCount)
    }

    @Test
    fun testASecondTapWhileAddingAddsNothing() = runTest {
        // Given
        val vm = viewModel().findBatman()
        adds.gate = CompletableDeferred()

        // When
        vm.choose(issue, ScanMode.ADD)
        assertTrue(vm.state.value.isAdding)
        assertFalse(vm.state.value.canFind)
        vm.choose(issue, ScanMode.ADD)
        adds.gate?.complete(Unit)

        // Then
        assertEquals(1, adds.added.size)
        assertFalse(vm.state.value.isAdding)
    }
}
