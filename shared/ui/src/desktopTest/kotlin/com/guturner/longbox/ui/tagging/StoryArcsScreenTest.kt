package com.guturner.longbox.ui.tagging

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.collecting.usecases.LookupStoryArcInCatalogUseCase
import com.guturner.longbox.domain.collecting.usecases.RefreshComicBookCollectionUseCase
import com.guturner.longbox.domain.collecting.usecases.ToggleUserStoryArcUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.usecases.SaveUserStoryArcUseCase
import com.guturner.longbox.presentation.tagging.views.StoryArcBuilderViewModel
import com.guturner.longbox.presentation.tagging.views.UserStoryArcsViewModel
import com.guturner.longbox.testing.FakeUserStoryArcRepository
import com.guturner.longbox.ui.FakeCatalog
import com.guturner.longbox.ui.FakeCatalogSearch
import com.guturner.longbox.ui.FakeLibrary
import com.guturner.longbox.ui.FakePlatform
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.NOWHERE
import com.guturner.longbox.ui.await
import com.guturner.longbox.ui.awaitText
import com.guturner.longbox.ui.click
import kotlinx.coroutines.test.advanceTimeBy
import kotlin.test.Test
import kotlin.test.assertEquals

/** The user's list of story arcs with the real view model. */
@OptIn(ExperimentalTestApi::class)
class StoryArcsScreenTest {

    private val mine = UserStoryArc(UserStoryArcId("mine"), "Favourites")
    private val owls = UserStoryArc(UserStoryArcId("owls"), "Court of Owls", catalogId = StoryArcId(1))
    private val arcs = FakeUserStoryArcRepository(initial = listOf(mine, owls))
    private val library = FakeLibrary()

    private fun ComposeUiTest.showArcs() {
        val viewModel = UserStoryArcsViewModel(arcs, library, ToggleUserStoryArcUseCase(arcs, library), RefreshComicBookCollectionUseCase(library))
        val builder =
            StoryArcBuilderViewModel(FakeCatalogSearch(), LookupStoryArcInCatalogUseCase(FakeCatalog()), SaveUserStoryArcUseCase(arcs), arcs, library)
        setContent {
            CompositionLocalProvider(LocalPlatform provides FakePlatform()) { StoryArcsScreen(viewModel, builder, NOWHERE, onOpenArc = {}) }
        }
        awaitText(if (arcs.arcs.value.isEmpty()) "No arcs yet." else "Favourites", substring = true)
    }

    private fun ComposeUiTest.remove(index: Int) {
        onAllNodes(hasContentDescription("Options", substring = true))[index].performClick()
        click("Remove")
    }

    @Test
    fun testRemovingAnArcSaysHowToGetItBackOnlyIfItCanBe() = runComposeUiTest {
        // Given: A to Z, so Court of Owls first
        showArcs()

        // When / Then
        remove(0)
        awaitText("add it again from the catalog to undo", substring = true).assertExists()
        click("Cancel")

        // When / Then
        remove(1)
        awaitText("Remove Favourites?")
        onNodeWithText("add it again from the catalog to undo", substring = true).assertDoesNotExist()
        onAllNodesWithText("Remove").onLast().performClick()
        await { arcs.arcs.value == listOf(owls) }
    }

    @Test
    fun testWithNoArcsTheListSaysHowToAddOne() = runComposeUiTest {
        // Given
        arcs.arcs.value = emptyList()

        // When
        showArcs()

        // Then
        awaitText("Tap + to add a story arc", substring = true).assertExists()
    }

    @Test
    fun testAnArcThatCantBeRemovedStaysAndTheReasonGoesAway() = runComposeUiTest {
        // Given
        showArcs()
        arcs.error = ApplicationError.Offline

        // When
        remove(0)
        onAllNodesWithText("Remove").onLast().performClick()

        // Then
        awaitText("Can't reach the server. Is Tailscale connected?")
        assertEquals(2, arcs.arcs.value.size)
        mainClock.advanceTimeBy(10_000)
        await { onAllNodesWithText("Can't reach the server. Is Tailscale connected?").fetchSemanticsNodes().isEmpty() }
    }
}
