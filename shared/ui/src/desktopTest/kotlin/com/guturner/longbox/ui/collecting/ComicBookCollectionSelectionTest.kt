package com.guturner.longbox.ui.collecting

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.collecting.entities.ComicBookIssueNumber
import com.guturner.longbox.domain.collecting.entities.ComicBookSeries
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.collecting.usecases.RefreshComicBookCollectionUseCase
import com.guturner.longbox.domain.collecting.usecases.RemoveComicBookFromCollectionUseCase
import com.guturner.longbox.domain.collecting.usecases.ToggleUserStoryArcUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.session.entities.SyncState
import com.guturner.longbox.domain.session.repositories.SyncRepository
import com.guturner.longbox.domain.sorting.usecases.ViewComicBookCollectionUseCase
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort
import com.guturner.longbox.domain.tagging.repositories.UserStoryArcRepository
import com.guturner.longbox.presentation.collecting.views.ComicBookCollectionViewModel
import com.guturner.longbox.presentation.tagging.views.UserStoryArcsViewModel
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.PlatformServices
import com.guturner.longbox.ui.ScannerContent
import com.guturner.longbox.ui.components.CoverSize
import com.guturner.longbox.ui.navigation.NavigationActions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlin.test.Test
import kotlin.test.assertEquals

/** The library's selection with real view models: Deselect All (FIX-92), and letting go once an action is done (FIX-94). */
@OptIn(ExperimentalTestApi::class)
class ComicBookCollectionSelectionTest {

    private fun batman(issue: Int) = ComicBook(
        id = ComicBookId(issue.toLong()),
        publisher = ComicBookPublisher(PublisherId(2), "DC Comics"),
        series = ComicBookSeries(ComicBookSeriesId(10), "Batman", "Batman", 3, 2016),
        issueNumber = ComicBookIssueNumber("$issue"),
        title = null,
        coverDate = null,
        storeDate = null,
        summary = null,
        coverA = ComicBookCover("Cover A", null, null),
        variantCovers = emptyList(),
        credits = emptyList(),
        storyArcs = emptyList(),
        upc = null,
    )

    private fun entry(issue: Int) = ComicBookCollectionEntry(
        id = ComicBookCollectionEntryId("e$issue"),
        scannedBarcode = "7596060955820011$issue",
        state = ComicBookCollectionEntryLifecycleState.IN_STACK,
        comicBook = batman(issue),
        ownedCoverName = null,
        addedAtEpochMillis = 0,
    )

    private val e1 = entry(1)
    private val e2 = entry(2)
    private val e3 = entry(3)
    private val courtOfOwls = UserStoryArc(UserStoryArcId("owls"), "Court of Owls")

    private val collection = FakeCollection(listOf(e1, e2, e3))
    private val arcs = FakeArcs(listOf(courtOfOwls))
    private val priceChecked = mutableListOf<ComicBookCollectionEntry>()
    private var arcsPageOpened = 0
    private var tasksOpened = 0
    private val sync = FakeSync()

    private val library = ComicBookCollectionViewModel(
        viewComicBookCollectionUseCase = ViewComicBookCollectionUseCase(collection),
        refreshComicBookCollectionUseCase = RefreshComicBookCollectionUseCase(collection),
        removeComicBookFromCollectionUseCase = RemoveComicBookFromCollectionUseCase(collection),
        syncRepository = sync,
    )
    private val storyArcs = UserStoryArcsViewModel(
        arcs,
        collection,
        ToggleUserStoryArcUseCase(arcs, collection),
        RefreshComicBookCollectionUseCase(collection),
    )

    private val platform = object : PlatformServices {
        override suspend fun openSignIn(pageFor: suspend (returnTo: String) -> String?): String? = null

        override val scanner: ScannerContent? = null
    }

    private fun ComposeUiTest.showLibrary() {
        setContent {
            CompositionLocalProvider(LocalPlatform provides platform) {
                ComicBookCollectionScreen(
                    viewModel = library,
                    activeContainer = null,
                    navigation = NavigationActions(onBack = {}, onGoHome = {}, onOpenSettings = {}, onOpenMenuItem = {}),
                    onOpenComic = {},
                    onScan = null,
                    onAddManually = {},
                    coverSize = CoverSize.SMALL,
                    storyArcs = storyArcs,
                    onBrowseArcs = { arcsPageOpened++ },
                    onPriceCheck = { priceChecked += it },
                    onOpenTasks = { tasksOpened++ },
                )
            }
        }
        waitUntil(timeoutMillis = 5_000) { library.state.value.comicBookCollectionEntries.size == 3 }
    }

    /** Selects [entries] and waits for the screen to show it: the state reaches the screen on the main dispatcher. */
    private fun ComposeUiTest.select(vararg entries: ComicBookCollectionEntry) {
        library.enterSelectionMode(entries.first().id)
        entries.drop(1).forEach { library.toggleSelection(it.id) }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("${entries.size} selected").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun ComposeUiTest.pick(action: String) {
        onNodeWithContentDescription("Choose selection action").performClick()
        onNodeWithText(action).performClick()
    }

    private fun ComposeUiTest.awaitNothingSelected() = waitUntil(timeoutMillis = 5_000) { library.state.value.selectedEntries.isEmpty() }

    @Test
    fun testDeselectAllLeavesSelectionMode() = runComposeUiTest {
        // Given
        showLibrary()
        select(e1, e2)
        onNodeWithText("2 selected").assertIsDisplayed()

        // When
        onNodeWithText("Deselect All").performClick()

        // Then: no selection, and the bar goes with it
        awaitNothingSelected()
        onNodeWithText("Deselect All").assertDoesNotExist()
    }

    @Test
    fun testAddingAnArcLetsGoOfTheComicsAndKeepsTheActionForTheNextBatch() = runComposeUiTest {
        // Given
        showLibrary()
        select(e1, e2)

        // When: Court of Owls is added to both
        pick("Add To Story Arc")
        onNodeWithText("Court of Owls").performClick()

        // Then: saved to both, and they're no longer selected
        awaitNothingSelected()
        assertEquals(listOf(courtOfOwls.id to listOf(e1.id, e2.id)), arcs.attached)

        // When: the next batch is picked
        select(e3)

        // Then: one tap adds it to the next batch too
        onNodeWithText("Add 1 To Story Arc").assertIsDisplayed()
    }

    @Test
    fun testNewArcGoesToTheArcsPageWithoutAttachingAnything() = runComposeUiTest {
        // Given
        showLibrary()
        select(e1, e2)
        pick("Add To Story Arc")

        // When
        onNodeWithText("+ New arc").performClick()

        // Then: off to the arcs page (FIX-97); nothing made or attached here, and the sheet is put away for the trip
        assertEquals(1, arcsPageOpened)
        assertEquals(emptyList(), arcs.created)
        assertEquals(emptyList(), arcs.attached)
        onNodeWithText("+ New arc").assertDoesNotExist()
    }

    @Test
    fun testAnArcThatCantBeSavedKeepsTheComicsSelected() = runComposeUiTest {
        // Given: the server can't be reached
        showLibrary()
        select(e1, e2)
        arcs.failure = ApplicationError.Offline

        // When
        pick("Add To Story Arc")
        onNodeWithText("Court of Owls").performClick()
        waitUntil(timeoutMillis = 5_000) { storyArcs.state.value.busyArcIds.isEmpty() && storyArcs.state.value.message != null }

        // Then: still picked, to try again
        assertEquals(listOf(e1.id, e2.id), library.state.value.selectedEntries)
    }

    @Test
    fun testPriceCheckLetsGoOfTheComic() = runComposeUiTest {
        // Given
        showLibrary()
        select(e1)

        // When
        pick("Price Check")

        // Then: checked, and no longer selected
        awaitNothingSelected()
        assertEquals(listOf(e1), priceChecked)
    }

    @Test
    fun testASyncingMessageOpensTheTasks() = runComposeUiTest {
        // Given (FEAT-52)
        showLibrary()
        sync.state.update { it.copy(pendingChanges = 2) }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("Syncing 2 change(s)…").fetchSemanticsNodes().isNotEmpty() }

        // When
        onNodeWithText("Syncing 2 change(s)…").performClick()

        // Then
        assertEquals(1, tasksOpened)
    }

    private class FakeCollection(entries: List<ComicBookCollectionEntry>) : ComicBookCollectionRepository {
        val entries = MutableStateFlow(entries)

        override fun observeComicBookCollectionEntries(): Flow<List<ComicBookCollectionEntry>> = entries

        override suspend fun refreshComicBookCollection(): Result<Unit> = Result.Success(Unit)

        override suspend fun removeComicBookCollectionEntry(id: ComicBookCollectionEntryId): Result<Unit> {
            entries.update { list -> list.filterNot { it.id == id } }
            return Result.Success(Unit)
        }
    }

    private class FakeSync : SyncRepository {
        override val state = MutableStateFlow(SyncState(isServerReachable = true, pendingChanges = 0, lastSyncedAtEpochMillis = 0))

        override suspend fun syncNow(): Result<Unit> = Result.Success(Unit)
    }

    private class FakeArcs(arcs: List<UserStoryArc>) : UserStoryArcRepository {
        private val arcs = MutableStateFlow(arcs)
        val attached = mutableListOf<Pair<UserStoryArcId, List<ComicBookCollectionEntryId>>>()
        val created = mutableListOf<UserStoryArc>()
        var failure: ApplicationError? = null

        override fun observeArcs(): Flow<List<UserStoryArc>> = arcs

        override suspend fun refreshArcs(): Result<Unit> = Result.Success(Unit)

        override suspend fun createArc(draft: UserStoryArcDraft): Result<UserStoryArc> {
            val arc = UserStoryArc(UserStoryArcId("new-${created.size}"), draft.name)
            created += arc
            arcs.update { it + arc }
            return Result.Success(arc)
        }

        override suspend fun updateArc(
            id: UserStoryArcId,
            draft: UserStoryArcDraft,
        ): Result<UserStoryArc> = error("Not used")

        override suspend fun deleteArc(id: UserStoryArcId): Result<Unit> = error("Not used")

        override suspend fun attachArc(
            id: UserStoryArcId,
            entryIds: List<ComicBookCollectionEntryId>,
        ): Result<Unit> {
            failure?.let { return Result.Failure(it) }
            attached += id to entryIds
            return Result.Success(Unit)
        }

        override suspend fun detachArc(
            id: UserStoryArcId,
            entryId: ComicBookCollectionEntryId,
        ): Result<Unit> = error("Not used")

        override fun observeSort(): Flow<UserStoryArcSort> = MutableStateFlow(UserStoryArcSort.DEFAULT)

        override suspend fun saveSort(sort: UserStoryArcSort): Result<Unit> = error("Not used")
    }
}
