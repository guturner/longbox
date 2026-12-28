package com.guturner.longbox.ui.sorting

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.ComicBookDividerDraft
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository
import com.guturner.longbox.presentation.sorting.views.ContainerViewModel
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.PlatformServices
import com.guturner.longbox.ui.ScannerContent
import com.guturner.longbox.ui.navigation.NavigationActions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlin.test.Test
import kotlin.test.assertEquals

/** The shelves' bar, and the hourglass on a syncing container. */
@OptIn(ExperimentalTestApi::class)
class ContainersScreenMenuTest {

    private val opened = mutableListOf<String>()

    private val platform = object : PlatformServices {
        override suspend fun openSignIn(pageFor: suspend (returnTo: String) -> String?): String? = null

        override val scanner: ScannerContent? = null
    }

    private val shelved = MutableStateFlow(emptyList<Container>())

    /** Only [shelved]; nothing here is changed. */
    private val containers = object : ContainerRepository {
        override fun observeContainers(): Flow<List<Container>> = shelved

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

        override fun observeLibrarySort(): Flow<ComicBookCollectionSortSpec> = flowOf()

        override suspend fun updateLibrarySort(sort: ComicBookCollectionSortSpec): Result<Unit> = error("not used")

        override suspend fun addDivider(
            id: ContainerId,
            draft: ComicBookDividerDraft,
            position: Int,
        ): Result<Container> = error("not used")

        override suspend fun updateDivider(
            id: ContainerId,
            dividerId: ComicBookDividerId,
            draft: ComicBookDividerDraft,
        ): Result<Container> = error("not used")

        override suspend fun moveDivider(
            id: ContainerId,
            dividerId: ComicBookDividerId,
            position: Int,
        ): Result<Container> = error("not used")

        override suspend fun removeDivider(
            id: ContainerId,
            dividerId: ComicBookDividerId,
        ): Result<Container> = error("not used")

        override suspend fun moveComicBookCollectionEntryToContainer(
            comicBookCollectionEntryId: ComicBookCollectionEntryId,
            containerId: ContainerId,
        ): Result<ComicBookCollectionEntry> = error("not used")

        override suspend fun removeComicBookCollectionEntryFromContainer(
            comicBookCollectionEntryId: ComicBookCollectionEntryId,
        ): Result<ComicBookCollectionEntry> = error("not used")

        override fun observeContainerSlotMap(): Flow<List<String?>> = flowOf(emptyList())

        override suspend fun updateContainerSlotMap(map: List<String?>) = Unit
    }

    private fun ComposeUiTest.showShelves(shelfZoom: ShelfZoom = ShelfZoom.DEFAULT) {
        val viewModel = ContainerViewModel(containers, flowOf(emptyList()))
        setContent {
            CompositionLocalProvider(LocalPlatform provides platform) {
                ContainersScreen(
                    viewModel = viewModel,
                    onFilterByContainer = {},
                    navigation = NavigationActions(
                        onBack = null,
                        onGoHome = {},
                        onOpenSettings = { opened += "Settings" },
                        onOpenMenuItem = { opened += it.label },
                    ),
                    shelfZoom = shelfZoom,
                )
            }
        }
    }

    @Test
    fun testTheShelvesBarHasRefreshTheCogAndTheMenuButNoBack() = runComposeUiTest {
        // Given
        showShelves()

        // When
        onNodeWithContentDescription("Settings").performClick()
        onNodeWithContentDescription("Menu").performClick()
        onNodeWithText("Story Arcs").performClick()

        // Then
        assertEquals(listOf("Settings", "Story Arcs"), opened)
        onNodeWithContentDescription("Refresh").assertExists()
        onNodeWithContentDescription("Back").assertDoesNotExist()
    }

    private fun box(
        id: String,
        entryCount: Int,
    ) = Container(ContainerId(id), "Box $id", ContainerKind.SHORT_BOX, entryCount, createdAtEpochMillis = 0, countedAtEpochMillis = 1_000)

    @Test
    fun testAContainerStillSyncingHasAnHourglassAndTheServersCount() = runComposeUiTest {
        // Given: 40 comics in box a on the server, none here yet; box b really is empty
        shelved.value = listOf(box("a", entryCount = 40), box("b", entryCount = 0))

        // When
        showShelves()

        // Then
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("40/150", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithContentDescription("Syncing comics").assertExists()
    }

    @Test
    fun testTheHourglassShowsZoomedAllTheWayOut() = runComposeUiTest {
        // Given
        shelved.value = listOf(box("a", entryCount = 40))

        // When
        showShelves(ShelfZoom.WHOLE_SHELF)

        // Then
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("40/150")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithContentDescription("Syncing comics").assertExists()
    }
}
