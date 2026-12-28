package com.guturner.longbox.ui.collecting

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.collecting.entities.CharacterRef
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionLinkRepository
import com.guturner.longbox.domain.collecting.usecases.LookupComicBookInCatalogUseCase
import com.guturner.longbox.domain.collecting.usecases.RefreshComicBookCollectionUseCase
import com.guturner.longbox.domain.collecting.usecases.ToggleUserStoryArcUseCase
import com.guturner.longbox.domain.collecting.usecases.UnlinkComicBookUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.CharacterId
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.crediting.constants.ComicBookCreatorRole
import com.guturner.longbox.domain.crediting.entities.ComicBookCreatorCredit
import com.guturner.longbox.domain.crediting.entities.ComicBookCreatorRef
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcRef
import com.guturner.longbox.presentation.collecting.views.ComicBookDetailViewModel
import com.guturner.longbox.presentation.tagging.views.UserStoryArcsViewModel
import com.guturner.longbox.testing.FakePullListRepository
import com.guturner.longbox.testing.FakeUserStoryArcRepository
import com.guturner.longbox.ui.FakeCatalog
import com.guturner.longbox.ui.FakeLibrary
import com.guturner.longbox.ui.FakePlatform
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.NOWHERE
import com.guturner.longbox.ui.await
import com.guturner.longbox.ui.awaitText
import com.guturner.longbox.ui.click
import com.guturner.longbox.ui.containerNamed
import com.guturner.longbox.ui.copyOf
import com.guturner.longbox.ui.issue
import kotlin.test.Test
import kotlin.test.assertEquals

/** A comic's page with the real view model, over an in-memory library, catalog and pull list. */
@OptIn(ExperimentalTestApi::class)
class ComicBookDetailScreenTest {

    private val snyder = ComicBookCreatorRef(ComicBookCreatorId(1), "Scott Snyder")
    private val capullo = ComicBookCreatorRef(ComicBookCreatorId(2), "Greg Capullo")
    private val batman = issue(
        "Batman",
        1,
        credits = listOf(
            ComicBookCreatorCredit(capullo, setOf(ComicBookCreatorRole.PENCILLER)),
            ComicBookCreatorCredit(snyder, setOf(ComicBookCreatorRole.WRITER)),
        ),
    ).copy(summary = "Bruce Wayne learns of the Court.", characters = listOf(CharacterRef(CharacterId(7), "Batman")))
    private val box = containerNamed("Box", entryCount = 1)
    private val fullBox = containerNamed("Full Box", ContainerKind.SHORT_BOX, entryCount = 150)
    private val stack = containerNamed("Stack", ContainerKind.STACK, entryCount = 5)
    private val copy = copyOf(batman, id = "copy", container = box)
    private val library = FakeLibrary(listOf(copy), listOf(box, fullBox, stack))
    private val catalog = FakeCatalog(issues = listOf(batman))
    private val arcs = FakeUserStoryArcRepository(initial = listOf(UserStoryArc(UserStoryArcId("owls"), "Court of Owls")))
    private val pullList = FakePullListRepository()
    private var linkFailure: ApplicationError? = null
    private val links = object : ComicBookCollectionLinkRepository {
        override suspend fun linkComicBookCollectionEntry(
            entryId: ComicBookCollectionEntryId,
            comicBookId: ComicBookId,
        ): Result<Unit> = Result.Success(Unit)

        override suspend fun unlinkComicBookCollectionEntry(entryId: ComicBookCollectionEntryId): Result<Unit> =
            linkFailure?.let { Result.Failure(it) } ?: Result.Success(Unit)
    }
    private val opened = mutableListOf<Any>()

    private fun ComposeUiTest.showComic() {
        val viewModel = ComicBookDetailViewModel(
            batman.id,
            LookupComicBookInCatalogUseCase(catalog),
            library,
            pullList,
            unlinkComicBookUseCase = UnlinkComicBookUseCase(links),
        )
        val arcsViewModel = UserStoryArcsViewModel(arcs, library, ToggleUserStoryArcUseCase(arcs, library), RefreshComicBookCollectionUseCase(library))
        val libraryViewModel = library.viewModel()
        setContent {
            CompositionLocalProvider(LocalPlatform provides FakePlatform()) {
                ComicBookDetailScreen(
                    viewModel,
                    NOWHERE,
                    onOpenCreator = { opened += it },
                    onOpenStoryArc = {},
                    onRemoveCopy = libraryViewModel::remove,
                    containers = library.containers.value,
                    onMoveToContainer = libraryViewModel::moveToContainer,
                    onRemoveFromContainer = libraryViewModel::removeFromContainer,
                    onCreateAndMove = { id, name, kind -> libraryViewModel.createContainerAndMove(name, kind, id) },
                    storyArcs = arcsViewModel,
                    onBrowseArcs = { opened += "arcs" },
                    onShowCharacter = { opened += it },
                )
            }
        }
    }

    private fun ComposeUiTest.tap(text: String) {
        awaitText(text).performScrollTo().performClick()
    }

    @Test
    fun testCreditsStartWithTheWriterAndLeadToEachCreator() = runComposeUiTest {
        // Given
        showComic()
        awaitText("Bruce Wayne learns of the Court.").assertExists()

        // When
        if (onAllNodesWithText("Scott Snyder").fetchSemanticsNodes().isEmpty()) tap("Credits")
        val tops = listOf("Scott Snyder", "Greg Capullo").map { awaitText(it).getUnclippedBoundsInRoot().top }
        tap("Greg Capullo")

        // Then
        assertEquals(tops.sorted(), tops)
        assertEquals(listOf<Any>(capullo.id), opened)
    }

    @Test
    fun testTheCopyIsMovedTakenOutOrPutInANewBox() = runComposeUiTest {
        // Given
        showComic()

        // When / Then: where it is, and what's full, can't be picked
        tap("Move")
        awaitText("Move to container")
        listOf("Current", "Full").forEach { awaitText(it).assertExists() }
        click("Stack")
        await { library.containerOf(copy.id) == "Stack" }

        // When / Then
        tap("Move")
        click("Remove from container")
        await { library.containerOf(copy.id) == null }

        // When / Then
        tap("Move")
        click("+ Create new container")
        onNodeWithText("Name").performTextInput("Owls Box")
        click("Create")
        await { library.containerOf(copy.id) == "Owls Box" }
    }

    @Test
    fun testAnArcIsPutOnTheCopy() = runComposeUiTest {
        // Given
        showComic()
        awaitText("Bruce Wayne learns of the Court.")

        // When
        onNodeWithContentDescription("Edit arcs").performScrollTo().performClick()
        awaitText("Arcs for this copy")
        click("Court of Owls")

        // Then
        await { arcs.attached.value[UserStoryArcId("owls")] == setOf(copy.id) }

        // When
        click("+ New arc")

        // Then
        assertEquals(listOf<Any>("arcs"), opened)
    }

    @Test
    fun testUnlinkingWithNoSignalSaysItCouldnt() = runComposeUiTest {
        // Given
        library.comics.value = listOf(copy.copy(isLinkedByHand = true))
        linkFailure = ApplicationError.Offline
        showComic()

        // When
        tap("Unlink")

        // Then
        awaitText("Couldn't unlink").assertExists()
        click("OK")
        await { onAllNodesWithText("Couldn't unlink").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun testNeverOpenedBeforeAndNoSignal() = runComposeUiTest {
        // Given
        catalog.failure = ApplicationError.Offline

        // When
        showComic()

        // Then
        awaitText("Can't reach the server. Is Tailscale connected?").assertExists()
    }

    @Test
    fun testAnArcOnOnlySomeOfTheCopiesIsShownAsThat() = runComposeUiTest {
        // Given
        library.comics.value =
            listOf(
                copy.copy(userStoryArcs = listOf(UserStoryArcRef(UserStoryArcId("owls"), "Court of Owls"))),
                copy.copy(id = ComicBookCollectionEntryId("second")),
            )
        showComic()

        // When
        awaitText("Bruce Wayne learns of the Court.")
        onNodeWithContentDescription("Edit arcs").performScrollTo().performClick()

        // Then
        awaitText("Arcs for your 2 copies").assertExists()
        onNode(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Indeterminate)).assertExists()
    }

    @Test
    fun testAComicWithNothingWrittenAboutItShowsOnlyWhatThereIs() = runComposeUiTest {
        // Given
        catalog.issues = listOf(batman.copy(summary = null, credits = emptyList(), characters = null))
        library.comics.value = emptyList()

        // When
        showComic()

        // Then
        awaitText("Cover A", substring = true)
        listOf("Issue Summary", "Credits", "Your Collection").forEach { onNodeWithText(it).assertDoesNotExist() }
    }
}
