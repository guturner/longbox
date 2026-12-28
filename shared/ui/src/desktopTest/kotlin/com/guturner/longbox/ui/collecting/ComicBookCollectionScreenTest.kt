package com.guturner.longbox.ui.collecting

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.crediting.constants.ComicBookCreatorRole
import com.guturner.longbox.domain.crediting.entities.ComicBookCreatorCredit
import com.guturner.longbox.domain.crediting.entities.ComicBookCreatorRef
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSortField
import com.guturner.longbox.domain.sorting.constants.ComicBookDividerColor
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionQueryFilter
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortLevel
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.ComicBookDivider
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.ui.FakeLibrary
import com.guturner.longbox.ui.FakePlatform
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.NOWHERE
import com.guturner.longbox.ui.await
import com.guturner.longbox.ui.awaitText
import com.guturner.longbox.ui.click
import com.guturner.longbox.ui.collecting.ComicBookCollectionScreen
import com.guturner.longbox.ui.components.CoverSize
import com.guturner.longbox.ui.containerNamed
import com.guturner.longbox.ui.copyOf
import com.guturner.longbox.ui.issue
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.advanceTimeBy
import kotlin.test.Test
import kotlin.test.assertEquals

/** The library and a box in it, with the real view model over an in-memory library. */
@OptIn(ExperimentalTestApi::class)
class ComicBookCollectionScreenTest {

    private val snyder = ComicBookCreatorCredit(ComicBookCreatorRef(ComicBookCreatorId(1), "Scott Snyder"), setOf(ComicBookCreatorRole.WRITER))
    private val shortBox = containerNamed("Short Box", ContainerKind.SHORT_BOX, entryCount = 150)
    private val stack = containerNamed("Stack", ContainerKind.STACK)
    private val box = containerNamed("Box", entryCount = 2, dividers = listOf(ComicBookDivider(ComicBookDividerId("d"), "Owls", ComicBookDividerColor.PINK, 0)))
    private val batman = copyOf(issue("Batman", 1, credits = listOf(snyder)), id = "batman", container = box)
    private val saga = copyOf(issue("Saga", 2, publisher = "Image Comics"), id = "saga", container = box)
    private val unmatched = copyOf(null, id = "unmatched", state = ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED)
    private val library = FakeLibrary(listOf(batman, saga), listOf(box, shortBox, stack))
    private val viewModel = library.viewModel()

    private val opened = mutableListOf<ComicBookId>()
    private val linked = mutableListOf<ComicBookCollectionEntry>()
    private var tasksOpened = 0
    private var syncing = emptySet<ContainerId>()
    private var scans = 0

    private fun ComposeUiTest.showLibrary(inside: Container? = null) {
        inside?.let { viewModel.showOnly(ComicBookCollectionQueryFilter(containerIds = setOf(it.id))) }
        setContent {
            val containers by library.containers.collectAsState()
            CompositionLocalProvider(LocalPlatform provides FakePlatform()) {
                ComicBookCollectionScreen(
                    viewModel = viewModel,
                    activeContainer = inside,
                    navigation = NOWHERE,
                    onOpenComic = { opened += it },
                    onScan = { scans++ },
                    onAddManually = {},
                    coverSize = CoverSize.SMALL,
                    containers = containers,
                    syncingContainerIds = syncing,
                    onLinkByHand = { linked += it },
                    onOpenTasks = { tasksOpened++ },
                )
            }
        }
        await { viewModel.state.value.comicBookCollectionEntries.isNotEmpty() }
    }

    private fun shownTitles() = viewModel.state.value.comicBookCollectionEntries.map { it.comicBook?.series?.name }

    @Test
    fun testTheOrderIsBuiltLevelByLevel() = runComposeUiTest {
        // Given
        showLibrary()
        onNodeWithContentDescription("Sort").performClick()
        awaitText("No custom sort active. Using default order.")

        // When: by title from Z, then by whatever comes next, then neither
        click("+ Add level")
        awaitText("↑ Asc").performClick()
        click("+ Add level")
        awaitText("Then by").assertIsDisplayed()
        onAllNodesWithText("✕")[1].performClick()
        click("Apply")

        // Then
        await { shownTitles() == listOf("Saga", "Batman") }
        assertEquals(
            ComicBookCollectionSortSpec(listOf(ComicBookCollectionSortLevel(ComicBookCollectionSortField.TITLE, ascending = false))),
            library.librarySort.value,
        )

        // When: another field for the same level, then no order at all
        onNodeWithContentDescription("Sort").performClick()
        onAllNodesWithText(ComicBookCollectionSortField.TITLE.label)[0].performClick()
        click(ComicBookCollectionSortField.PUBLISHER.label)
        click("Apply")
        await { library.librarySort.value.levels.single().field == ComicBookCollectionSortField.PUBLISHER }
        onNodeWithContentDescription("Sort").performClick()
        click("Clear")

        // Then
        await { library.librarySort.value.levels.isEmpty() }
    }

    @Test
    fun testFiltersNarrowTheLibraryAndAreClearedTogether() = runComposeUiTest {
        // Given
        showLibrary()
        fun openFilter() = onNodeWithContentDescription("Filter").performClick()

        // When
        openFilter()
        click("Writer")
        click("Scott Snyder")
        click("Done")

        // Then
        await { shownTitles() == listOf("Batman") }

        // When: the menu counts what's on, and clears it
        openFilter()
        awaitText("Writer (1)")
        click("Clear all")

        // Then
        await { shownTitles().size == 2 }
    }

    @Test
    fun testEachKindOfFilterListsWhatTheLibraryHas() = runComposeUiTest {
        // Given
        showLibrary()

        // When / Then
        mapOf("Title" to "Batman (2024)", "Publisher" to "Image Comics").forEach { (kind, choice) ->
            onNodeWithContentDescription("Filter").performClick()
            click(kind)
            awaitText(choice).assertIsDisplayed()
            click("Done")
        }
    }

    @Test
    fun testPickedComicsMoveToABoxWithRoom() = runComposeUiTest {
        // Given
        showLibrary()
        viewModel.enterSelectionMode(batman.id)

        // When: the dialog says which box is full, and a tap on it does nothing
        click("Move 1")
        awaitText("Move 1 comic to…")
        awaitText("Full").assertIsDisplayed()
        click("Stack")

        // Then
        await { library.containerOf(batman.id) == "Stack" }
        assertEquals("Box", library.containerOf(saga.id))
    }

    @Test
    fun testWithNoContainersThereIsNowhereToMoveTo() = runComposeUiTest {
        // Given
        library.containers.value = emptyList()
        showLibrary()
        viewModel.enterSelectionMode(batman.id)
        viewModel.toggleSelection(saga.id)

        // When
        click("Move 2")

        // Then
        awaitText("Move 2 comics to…")
        awaitText("No containers yet. Create one on the home screen first.").assertIsDisplayed()
        click("Cancel")
    }

    @Test
    fun testWhileSelectingATapPicksInsteadOfOpening() = runComposeUiTest {
        // Given
        showLibrary()

        // When
        onNodeWithText("#1").performTouchInput { longClick() }
        awaitText("1 selected")
        onNodeWithText("#2").performClick()
        awaitText("2 selected")
        onNodeWithText("#1").performTouchInput { longClick() }

        // Then
        awaitText("1 selected")
        assertEquals(listOf(saga.id), viewModel.state.value.selectedEntries)
        assertEquals(emptyList(), opened)

        // When
        click("Deselect All")
        await { !viewModel.state.value.isInSelectionMode }
        onNodeWithText("#1").performClick()

        // Then
        assertEquals(listOf(batman.comicBook!!.id), opened)
    }

    @Test
    fun testInsideABoxALongPressPicksTheComicAndATapPutsItBack() = runComposeUiTest {
        // Given: the box's first comic showing
        val plain = box.copy(dividers = emptyList())
        library.containers.value = listOf(plain)
        showLibrary(inside = plain)
        awaitText("1 of 2")

        // When / Then
        onRoot().performTouchInput { longClick(center) }
        awaitText("1 selected")
        assertEquals(listOf(batman.id), viewModel.state.value.selectedEntries)

        // When / Then
        onRoot().performTouchInput { click(center) }
        await { !viewModel.state.value.isInSelectionMode }
        assertEquals(emptyList(), opened)
    }

    @Test
    fun testAScanMetronDoesntKnowIsLookedAtLinkedRescannedOrRemoved() = runComposeUiTest {
        // Given
        library.comics.update { it + unmatched }
        showLibrary()
        fun lookAtIt() {
            onNodeWithText("Unknown").performClick()
            awaitText("Not found in catalog")
        }

        // When / Then: linked by hand
        lookAtIt()
        click("Link to a Metron issue…")
        assertEquals(listOf(unmatched), linked)

        // When / Then: scanned again, in place of this one
        lookAtIt()
        click("Re-scan")
        await { library.comics.value.none { it.id == unmatched.id } }
        assertEquals(1, scans)
    }

    @Test
    fun testEveryUnresolvedScanIsRemovedAtOnce() = runComposeUiTest {
        // Given
        library.comics.update { it + unmatched + copyOf(null, id = "waiting") }
        showLibrary()

        // When
        onNodeWithContentDescription("Menu").performClick()
        click("Remove all unresolved")

        // Then
        await { library.comics.value.map { it.id } == listOf(batman.id, saga.id) }
    }

    @Test
    fun testAChangeThatFailsSaysWhy() = runComposeUiTest {
        // Given
        showLibrary()
        library.failure = ApplicationError.Offline

        // When
        viewModel.remove(batman.id)

        // Then
        awaitText("Can't reach the server. Is Tailscale connected?").assertIsDisplayed()
        assertEquals(2, library.comics.value.size)
    }

    @Test
    fun testMessagesAboutSyncingFollowTheServer() = runComposeUiTest {
        // Given
        library.comics.update { it + copyOf(null, id = "waiting") }
        showLibrary()

        // Then: home, with one scan being looked up
        awaitText("Processing 1 comic(s)…").performClick()
        assertEquals(1, tasksOpened)

        // When: roaming
        library.sync.state.update { it.copy(isServerReachable = false) }

        // Then
        awaitText("Can't reach server · showing cached library · open Tailscale to connect").assertIsDisplayed()
        onNodeWithText("Processing 1 comic(s)…").assertDoesNotExist()

        // When: paused on purpose
        library.sync.state.update { it.copy(isPaused = true) }

        // Then
        awaitText("Syncing is paused").assertIsDisplayed()
    }

    @Test
    fun testABoxShowsItsPagesAndSwitchesToAGrid() = runComposeUiTest {
        // Given
        showLibrary(inside = box)
        awaitText("1 of 3").assertIsDisplayed()

        // When
        onNodeWithContentDescription("Switch to grid").performClick()

        // Then: the divider has no place among the covers
        awaitText("#2").assertIsDisplayed()
        onNodeWithText("1 of 3").assertDoesNotExist()

        // When
        onNodeWithContentDescription("Switch to box view").performClick()

        // Then
        awaitText("1 of 3").assertIsDisplayed()
    }

    @Test
    fun testADividerInTheBoxIsChangedAndTakenOut() = runComposeUiTest {
        // Given: on the divider's page
        showLibrary(inside = box)
        onNodeWithText("1 of 3").assertIsDisplayed()
        fun openDivider() = onAllNodes(hasContentDescription("Divider: ", substring = true))[0].performClick()

        // When
        openDivider()
        awaitText("Save")
        onAllNodes(hasSetTextAction() and hasText("Owls"))[0].performTextReplacement("Night")
        click("Save")

        // Then
        await { library.container("Box").dividers.single().title == "Night" }
        await { onAllNodes(hasContentDescription("Divider: Night")).fetchSemanticsNodes().isNotEmpty() }

        // When
        openDivider()
        click("Remove")

        // Then
        await { library.container("Box").dividers.isEmpty() }
    }

    @Test
    fun testATileSaysWhatsDifferentAboutACopy() = runComposeUiTest {
        // Given
        library.comics.value = listOf(batman.copy(ownedCoverName = "Cover B", copyCount = 3), saga, copyOf(null, id = "saved").copy(isQueuedOnDevice = true))

        // When
        showLibrary()

        // Then
        listOf("Variant", "×3", "Unknown", "—").forEach { onNodeWithText(it).assertExists() }

        // When: a scan still on the device is tapped
        onNodeWithText("Unknown").performClick()

        // Then: there's nothing to look at yet
        onNodeWithText("Still Processing").assertDoesNotExist()
    }

    @Test
    fun testABoxStillSyncingSaysSoWhetherOrNotSomeOfItIsHere() = runComposeUiTest {
        // Given: the box's comics are on their way
        syncing = setOf(box.id)
        showLibrary(inside = box)
        awaitText("Syncing comics…").assertIsDisplayed()

        // When: none of them are here
        library.comics.value = emptyList()
        library.containers.update { all -> all.map { it.copy(dividers = emptyList()) } }

        // Then: it doesn't pass for an empty box
        awaitText("Syncing", substring = true).performClick()
        assertEquals(1, tasksOpened)
    }

    @Test
    fun testAMessageGoesAwayByItself() = runComposeUiTest {
        // Given
        showLibrary()
        library.failure = ApplicationError.Offline
        viewModel.remove(batman.id)
        awaitText("Can't reach the server. Is Tailscale connected?")

        // When
        mainClock.advanceTimeBy(10_000)

        // Then
        await { viewModel.state.value.message == null }
    }

    @Test
    fun testThreeLevelsAreTheMost() = runComposeUiTest {
        // Given
        showLibrary()
        onNodeWithContentDescription("Sort").performClick()

        // When
        repeat(3) { click("+ Add level") }

        // Then
        onNodeWithText("+ Add level").assertDoesNotExist()

        // When: all taken off again
        repeat(3) { onAllNodesWithText("✕")[0].performClick() }
        click("Apply")

        // Then
        assertEquals(emptyList(), library.librarySort.value.levels)
    }
}
