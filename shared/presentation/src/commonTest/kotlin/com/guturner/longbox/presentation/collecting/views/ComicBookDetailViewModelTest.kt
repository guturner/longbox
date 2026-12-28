package com.guturner.longbox.presentation.collecting.views

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookAlias
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.usecases.LookupComicBookInCatalogUseCase
import com.guturner.longbox.domain.collecting.usecases.LookupStoryArcInCatalogUseCase
import com.guturner.longbox.domain.collecting.usecases.SaveComicBookAliasUseCase
import com.guturner.longbox.domain.collecting.usecases.UnlinkComicBookUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.PullListTracking
import com.guturner.longbox.presentation.FakeComicBookCatalogRepository
import com.guturner.longbox.presentation.FakeComicBookCollectionLinkRepository
import com.guturner.longbox.presentation.FakePullListRepository
import com.guturner.longbox.presentation.Fixtures
import com.guturner.longbox.presentation.collecting.states.ComicBookAliasEditorState
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.toUiMessage
import com.guturner.longbox.testing.FakeComicBookAliasRepository
import com.guturner.longbox.testing.FakeComicBookCollectionRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ComicBookDetailViewModelTest {

    private val dcComicBook = Fixtures.comicBook(1, Fixtures.dcComicBookPublisher)
    private val imageComicBook = Fixtures.comicBook(2, Fixtures.imageComicsComicBookPublisher)

    private val catalogRepository = FakeComicBookCatalogRepository(listOf(dcComicBook, imageComicBook))
    private val comicBookCollectionRepository = FakeComicBookCollectionRepository()

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(comicBookId: ComicBookId = dcComicBook.id) = ComicBookDetailViewModel(
        comicBookId = comicBookId,
        lookupComicBookInCatalogUseCase = LookupComicBookInCatalogUseCase(catalogRepository),
        comicBookCollectionRepository = comicBookCollectionRepository,
    )

    /** ownedCopies is WhileSubscribed: it only tracks the library while a screen is collecting it. */
    private fun TestScope.subscribeToOwnedCopies(vm: ComicBookDetailViewModel) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.ownedCopies.collect {} }
    }

    @Test
    fun testInitLoadsComicBookFromCatalog() = runTest {
        // Given / When
        val vm = viewModel()

        // Then
        val ready = assertIs<Loadable.Ready<ComicBook>>(vm.comicBook.value)
        assertEquals(dcComicBook, ready.value)
        assertEquals(listOf(dcComicBook.id), catalogRepository.lookups, "Opening the detail screen must look up exactly this comic, once")
    }

    @Test
    fun testShowsLoadingWhileLookupIsInFlight() = runTest {
        // Given: Metron is slow to answer
        val gate = CompletableDeferred<Unit>()
        catalogRepository.lookupGate = gate

        // When
        val vm = viewModel()

        // Then
        assertEquals(Loadable.Loading, vm.comicBook.value)
        gate.complete(Unit)
        testScheduler.runCurrent()
        assertIs<Loadable.Ready<ComicBook>>(vm.comicBook.value)
    }

    @Test
    fun testLookupFailureShowsFailedWithMessage() = runTest {
        // Given: the comic isn't in the catalog yet
        catalogRepository.lookupError = ApplicationError.NotFound

        // When
        val vm = viewModel()

        // Then
        assertEquals(Loadable.Failed(ApplicationError.NotFound.toUiMessage()), vm.comicBook.value)
    }

    @Test
    fun testRateLimitedLookupTellsUserWhenItWillRetry() = runTest {
        // Given: Metron's rate limit kicked in
        catalogRepository.lookupError = ApplicationError.RateLimited(retryAfterSeconds = 90)

        // When
        val vm = viewModel()

        // Then
        val failed = assertIs<Loadable.Failed>(vm.comicBook.value)
        assertTrue(failed.message.isError)
        assertEquals(ApplicationError.RateLimited(retryAfterSeconds = 90).toUiMessage(), failed.message)
    }

    @Test
    fun testLoadRetriesAfterFailure() = runTest {
        // Given: the first lookup failed while roaming
        catalogRepository.lookupError = ApplicationError.Offline
        val vm = viewModel()
        assertIs<Loadable.Failed>(vm.comicBook.value)

        // When: back on the home network, the user taps retry
        catalogRepository.lookupError = null
        vm.load()

        // Then
        val ready = assertIs<Loadable.Ready<ComicBook>>(vm.comicBook.value)
        assertEquals(dcComicBook, ready.value)
        assertEquals(2, catalogRepository.lookups.size)
    }

    @Test
    fun testReloadShowsLoadingInsteadOfStaleComic() = runTest {
        // Given: a comic is already on screen
        val vm = viewModel()
        assertIs<Loadable.Ready<ComicBook>>(vm.comicBook.value)
        val gate = CompletableDeferred<Unit>()
        catalogRepository.lookupGate = gate

        // When
        vm.load()

        // Then: the spinner shows while reloading
        assertEquals(Loadable.Loading, vm.comicBook.value, "A reload must show Loading, not leave stale data looking current")
        gate.complete(Unit)
        testScheduler.runCurrent()
        assertIs<Loadable.Ready<ComicBook>>(vm.comicBook.value)
    }

    @Test
    fun testOwnedCopiesIncludeOnlyEntriesForThisComic() = runTest {
        // Given: two copies of this issue (Cover A and a variant), another comic, and an unresolved scan
        comicBookCollectionRepository.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(E1, dcComicBook, ownedCoverName = "Cover A"),
            Fixtures.comicBookCollectionEntry(E2, dcComicBook, ownedCoverName = "Cover B Variant"),
            Fixtures.comicBookCollectionEntry(E3, imageComicBook),
            Fixtures.comicBookCollectionEntry(E4, comicBook = null, state = ComicBookCollectionEntryLifecycleState.PENDING),
        )
        val vm = viewModel()

        // When
        subscribeToOwnedCopies(vm)

        // Then
        assertEquals(listOf(E1, E2), vm.ownedCopies.value.map { it.id })
        assertEquals(listOf("Cover A", "Cover B Variant"), vm.ownedCopies.value.map { it.ownedCoverName })
    }

    @Test
    fun testOwnedCopiesEmptyWhenComicIsNotOwned() = runTest {
        // Given: the library only has a different comic
        comicBookCollectionRepository.entries.value = listOf(Fixtures.comicBookCollectionEntry(E1, imageComicBook))
        val vm = viewModel()

        // When
        subscribeToOwnedCopies(vm)

        // Then
        assertTrue(vm.ownedCopies.value.isEmpty())
    }

    @Test
    fun testOwnedCopiesUpdateWhenCollectionChanges() = runTest {
        // Given: viewing a comic the user doesn't own yet
        val vm = viewModel()
        subscribeToOwnedCopies(vm)
        assertTrue(vm.ownedCopies.value.isEmpty())

        // When: a scan of this comic resolves in the background
        comicBookCollectionRepository.entries.value = listOf(Fixtures.comicBookCollectionEntry(E1, dcComicBook))

        // Then
        assertEquals(
            listOf(E1),
            vm.ownedCopies.value.map { it.id },
            "The detail screen must show a newly-resolved copy without being reopened",
        )

        // When: the copy is removed from the library
        comicBookCollectionRepository.entries.value = emptyList()

        // Then
        assertTrue(vm.ownedCopies.value.isEmpty())
    }

    private companion object {
        val E1 = ComicBookCollectionEntryId("e1")
        val E2 = ComicBookCollectionEntryId("e2")
        val E3 = ComicBookCollectionEntryId("e3")
        val E4 = ComicBookCollectionEntryId("e4")
    }

    private val pullList = FakePullListRepository()

    private fun fullViewModel() = ComicBookDetailViewModel(
        comicBookId = dcComicBook.id,
        lookupComicBookInCatalogUseCase = LookupComicBookInCatalogUseCase(catalogRepository),
        comicBookCollectionRepository = comicBookCollectionRepository,
        pullListRepository = pullList,
        lookupStoryArcInCatalogUseCase = LookupStoryArcInCatalogUseCase(catalogRepository),
    )

    /** pullListTracking is WhileSubscribed, like ownedCopies. */
    private fun TestScope.subscribeToTracking(vm: ComicBookDetailViewModel) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.pullListTracking.collect {} }
    }

    @Test
    fun testTracksTheSeriesThenTheIssue() = runTest {
        // Given (FEAT-45)
        val vm = fullViewModel()
        subscribeToTracking(vm)

        // When
        vm.setSeriesTracked(true)
        vm.setIssueTracked(true)

        // Then
        assertEquals(listOf(PullListTracking.seriesEntry(dcComicBook), PullListTracking.issueEntry(dcComicBook)), pullList.entries.value)
        assertEquals(PullListTracking(tracksSeries = true, tracksIssue = true, alsoCoveredBy = null), vm.pullListTracking.value)
    }

    @Test
    fun testUntracksTheSeries() = runTest {
        // Given
        pullList.entries.value = listOf(PullListTracking.seriesEntry(dcComicBook))
        val vm = fullViewModel()
        subscribeToTracking(vm)

        // When
        vm.setSeriesTracked(false)

        // Then
        assertEquals(emptyList(), pullList.entries.value)
        assertEquals(PullListTracking(false, false, null), vm.pullListTracking.value)
    }

    @Test
    fun testShowsWhatElseCoversTheIssue() = runTest {
        // Given
        val dc = PullListEntry.ByPublisher(dcComicBook.publisher.name)
        pullList.entries.value = listOf(dc)

        // When
        val vm = fullViewModel()
        subscribeToTracking(vm)

        // Then
        assertEquals(dc, vm.pullListTracking.value?.alsoCoveredBy)
    }

    @Test
    fun testWithoutAPullListThereAreNoToggles() = runTest {
        // Given
        val vm = viewModel()
        subscribeToTracking(vm)

        // When: nothing happens rather than failing
        vm.setSeriesTracked(true)

        // Then
        assertEquals(null, vm.pullListTracking.value)
    }

    @Test
    fun testTogglesWaitForTheComic() = runTest {
        // Given: the comic is still loading
        val gate = CompletableDeferred<Unit>()
        catalogRepository.lookupGate = gate
        val vm = fullViewModel()

        // When
        vm.setIssueTracked(true)

        // Then
        assertEquals(emptyList(), pullList.entries.value)
        gate.complete(Unit)
    }

    @Test
    fun testAnExpandedArcLoadsOnce() = runTest {
        // Given
        val arc = StoryArc(StoryArcId(61292, IntegrationId.COMICVINE), "DC K.O.", "A tournament.", null)
        catalogRepository.storyArcs += arc
        val vm = fullViewModel()

        // When
        vm.loadStoryArc(arc.id)
        vm.loadStoryArc(arc.id)

        // Then
        assertEquals(Loadable.Ready(arc), vm.storyArcs.value[arc.id])
        assertEquals(listOf(arc.id), catalogRepository.storyArcLookups)
    }

    @Test
    fun testAFailedArcCanBeTriedAgain() = runTest {
        // Given
        val id = StoryArcId(7)
        val vm = fullViewModel()
        catalogRepository.lookupError = ApplicationError.Offline

        // When
        vm.loadStoryArc(id)
        val failed = vm.storyArcs.value[id]
        catalogRepository.lookupError = null
        catalogRepository.storyArcs += StoryArc(id, "The Zoo", null, null)
        vm.loadStoryArc(id)

        // Then
        assertIs<Loadable.Failed>(failed)
        assertEquals("The Zoo", assertIs<Loadable.Ready<StoryArc>>(vm.storyArcs.value[id]).value.name)
    }

    @Test
    fun testWithoutALookupArcsStayNamesOnly() = runTest {
        // Given
        val vm = viewModel()

        // When
        vm.loadStoryArc(StoryArcId(7))

        // Then
        assertEquals(emptyMap(), vm.storyArcs.value)
    }

    @Test
    fun testUnlinkSendsTheCopyBackToTheCatalog() = runTest {
        // Given: a copy linked to this comic by hand (FIX-93)
        val links = FakeComicBookCollectionLinkRepository()
        val copy = Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("e1"), comicBook = dcComicBook).copy(isLinkedByHand = true)
        links.links[copy.id] = dcComicBook.id
        val vm = ComicBookDetailViewModel(
            comicBookId = dcComicBook.id,
            lookupComicBookInCatalogUseCase = LookupComicBookInCatalogUseCase(catalogRepository),
            comicBookCollectionRepository = comicBookCollectionRepository,
            unlinkComicBookUseCase = UnlinkComicBookUseCase(links),
        )

        // When
        vm.unlink(copy)

        // Then
        assertTrue(links.links.isEmpty())
        assertEquals(null, vm.message.value)
    }

    @Test
    fun testAFailedUnlinkIsShownUntilSeen() = runTest {
        // Given
        val links = FakeComicBookCollectionLinkRepository().apply { error = ApplicationError.Offline }
        val copy = Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("e1"), comicBook = dcComicBook).copy(isLinkedByHand = true)
        val vm = ComicBookDetailViewModel(
            comicBookId = dcComicBook.id,
            lookupComicBookInCatalogUseCase = LookupComicBookInCatalogUseCase(catalogRepository),
            comicBookCollectionRepository = comicBookCollectionRepository,
            unlinkComicBookUseCase = UnlinkComicBookUseCase(links),
        )

        // When
        vm.unlink(copy)
        val shown = vm.message.value
        vm.messageShown()

        // Then
        assertEquals(ApplicationError.Offline.toUiMessage(), shown)
        assertEquals(null, vm.message.value)
    }

    @Test
    fun testWithoutLinksUnlinkDoesNothing() = runTest {
        // Given
        val vm = viewModel()

        // When
        vm.unlink(Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("e1"), comicBook = dcComicBook))

        // Then
        assertEquals(null, vm.message.value)
    }

    private val aliasRepository = FakeComicBookAliasRepository()

    private fun aliasingViewModel() = ComicBookDetailViewModel(
        comicBookId = dcComicBook.id,
        lookupComicBookInCatalogUseCase = LookupComicBookInCatalogUseCase(catalogRepository),
        comicBookCollectionRepository = comicBookCollectionRepository,
        saveComicBookAliasUseCase = SaveComicBookAliasUseCase(aliasRepository),
    )

    /** alias is WhileSubscribed, like ownedCopies. */
    private fun TestScope.subscribeToAlias(vm: ComicBookDetailViewModel) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.alias.collect {} }
    }

    @Test
    fun testTheAliasIsTheOneOnTheCopies() = runTest {
        // Given: the alias comes with the user's copies of the issue (FEAT-48)
        comicBookCollectionRepository.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(E1, dcComicBook).copy(alias = ComicBookAlias("Detective", "0.5")),
            Fixtures.comicBookCollectionEntry(E2, imageComicBook).copy(alias = ComicBookAlias("Elsewhere")),
        )
        val vm = aliasingViewModel()

        // When
        subscribeToAlias(vm)

        // Then
        assertEquals(ComicBookAlias("Detective", "0.5"), vm.alias.value)
        assertTrue(vm.canEditAlias)
    }

    @Test
    fun testEditingOpensOnTheAliasAsItStands() = runTest {
        // Given
        comicBookCollectionRepository.entries.value = listOf(Fixtures.comicBookCollectionEntry(E1, dcComicBook).copy(alias = ComicBookAlias(issueNumber = "0")))
        val vm = aliasingViewModel()
        subscribeToAlias(vm)

        // When
        vm.editAlias()

        // Then: blank where the catalog's applies
        assertEquals(ComicBookAliasEditorState(title = "", issueNumber = "0"), vm.aliasEditor.value)
    }

    @Test
    fun testSavingSendsTheAliasTrimmedAndCloses() = runTest {
        // Given
        comicBookCollectionRepository.entries.value = listOf(Fixtures.comicBookCollectionEntry(E1, dcComicBook))
        val vm = aliasingViewModel()
        vm.editAlias()

        // When
        vm.setAliasTitle("  Detective ")
        vm.setAliasIssueNumber("0.5")
        vm.saveAlias()

        // Then
        assertEquals(mapOf(dcComicBook.id to ComicBookAlias("Detective", "0.5")), aliasRepository.aliases)
        assertNull(vm.aliasEditor.value)
    }

    @Test
    fun testSavingShowsItsBusyThenCloses() = runTest {
        // Given: the server is slow to answer
        val gate = CompletableDeferred<Unit>()
        aliasRepository.gate = gate
        val vm = aliasingViewModel()
        vm.editAlias()
        vm.setAliasTitle("Detective")

        // When
        vm.saveAlias()

        // Then: a second tap while saving sends nothing more
        assertTrue(vm.aliasEditor.value!!.isSaving)
        assertFalse(vm.aliasEditor.value!!.canSave)
        vm.saveAlias()
        gate.complete(Unit)
        testScheduler.runCurrent()
        assertEquals(1, aliasRepository.saveCount)
        assertNull(vm.aliasEditor.value)
    }

    @Test
    fun testAFailedSaveKeepsTheEditorOpenAndSaysWhy() = runTest {
        // Given: away from home
        aliasRepository.error = ApplicationError.Offline
        val vm = aliasingViewModel()
        vm.editAlias()
        vm.setAliasTitle("Detective")

        // When
        vm.saveAlias()

        // Then: what was typed stays; typing again clears the message
        val editor = assertIs<ComicBookAliasEditorState>(vm.aliasEditor.value)
        assertEquals("Detective", editor.title)
        assertFalse(editor.isSaving)
        assertEquals(ApplicationError.Offline.toUiMessage(), editor.message)
        vm.setAliasTitle("Detective Comics")
        assertNull(vm.aliasEditor.value?.message)
    }

    @Test
    fun testClearingTakesTheAliasOff() = runTest {
        // Given
        comicBookCollectionRepository.entries.value = listOf(Fixtures.comicBookCollectionEntry(E1, dcComicBook).copy(alias = ComicBookAlias("Detective")))
        aliasRepository.aliases[dcComicBook.id] = ComicBookAlias("Detective")
        val vm = aliasingViewModel()
        subscribeToAlias(vm)
        vm.editAlias()

        // When
        vm.clearAlias()

        // Then
        assertTrue(aliasRepository.aliases.isEmpty())
        assertNull(vm.aliasEditor.value)
    }

    @Test
    fun testAnAliasTooLongCantBeSaved() = runTest {
        // Given
        val vm = aliasingViewModel()
        vm.editAlias()

        // When
        vm.setAliasTitle("x".repeat(101))

        // Then
        assertEquals("Title aliases are up to 100 characters.", vm.aliasEditor.value?.problem)
        assertFalse(vm.aliasEditor.value!!.canSave)
    }

    @Test
    fun testWithoutSavingAliasesThereIsNoEditor() = runTest {
        // Given
        val vm = viewModel()

        // When
        vm.editAlias()
        vm.saveAlias()

        // Then
        assertFalse(vm.canEditAlias)
        assertNull(vm.aliasEditor.value)
    }

    @Test
    fun testSavingWithTheEditorClosedDoesNothing() = runTest {
        // Given
        val vm = aliasingViewModel()

        // When
        vm.saveAlias()
        vm.setAliasTitle("Detective")

        // Then
        assertTrue(aliasRepository.aliases.isEmpty())
        assertNull(vm.aliasEditor.value)
    }
}
