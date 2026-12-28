package com.guturner.longbox.ui.tagging

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.collecting.usecases.LookupStoryArcInCatalogUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.usecases.SaveUserStoryArcUseCase
import com.guturner.longbox.presentation.tagging.views.StoryArcBuilderViewModel
import com.guturner.longbox.testing.FakeUserStoryArcRepository
import com.guturner.longbox.ui.FakeCatalog
import com.guturner.longbox.ui.FakeCatalogSearch
import com.guturner.longbox.ui.FakeLibrary
import com.guturner.longbox.ui.await
import com.guturner.longbox.ui.awaitText
import com.guturner.longbox.ui.click
import kotlin.test.Test
import kotlin.test.assertEquals

/** Adding a story arc with the real view model, from the catalog or the user's own. */
@OptIn(ExperimentalTestApi::class)
class StoryArcBuilderDialogTest {

    private val owls = StoryArcRef(StoryArcId(1), "Court of Owls")
    private val cityOfOwls = StoryArcRef(StoryArcId(2), "City of Owls")
    private val catalog = FakeCatalog(arcs = listOf(StoryArc(owls.id, owls.name, "Gotham's oldest secret.", null)))
    private val search = FakeCatalogSearch(listOf(owls, cityOfOwls))
    private val arcs = FakeUserStoryArcRepository(initial = listOf(UserStoryArc(UserStoryArcId("have"), cityOfOwls.name, catalogId = cityOfOwls.id)))
    private val viewModel by lazy {
        StoryArcBuilderViewModel(search, LookupStoryArcInCatalogUseCase(catalog), SaveUserStoryArcUseCase(arcs), arcs, FakeLibrary(), searchDebounceMillis = 0)
    }
    private var closes = 0

    private fun ComposeUiTest.showBuilder() = setContent {
        val state by viewModel.state.collectAsState()
        StoryArcBuilderDialog(state, viewModel, onDismiss = { closes++ })
    }

    private fun ComposeUiTest.type(
        field: String,
        text: String,
    ) = onNodeWithText(field).performTextInput(text)

    @Test
    fun testACatalogArcIsFoundAndAdded() = runComposeUiTest {
        // Given
        showBuilder()
        awaitText("Type at least", substring = true)

        // When
        type("Search arcs and events…", "owls")

        // Then: the one already on the list says so and can't be picked again
        awaitText("In your arcs").assertIsDisplayed()
        click("City of Owls")
        onNodeWithText("Add a story arc").assertIsDisplayed()

        // When
        click("Court of Owls")
        awaitText("Gotham's oldest secret.")
        click("Add")

        // Then
        await { closes == 1 }
        assertEquals(owls.id, arcs.arcs.value.last().catalogId)
    }

    @Test
    fun testAnArcCanBeAddedWithoutItsDescription() = runComposeUiTest {
        // Given
        showBuilder()
        type("Search arcs and events…", "court")
        awaitText("Court of Owls")
        catalog.failure = ApplicationError.Offline

        // When
        click("Court of Owls")
        awaitText("Couldn't load its description; it can still be added.").assertIsDisplayed()
        click("Add")

        // Then
        await { arcs.arcs.value.any { it.name == "Court of Owls" } }
    }

    @Test
    fun testASearchThatFailsOrFindsNothingSaysSo() = runComposeUiTest {
        // Given
        showBuilder()

        // When / Then
        search.failure = ApplicationError.Offline
        type("Search arcs and events…", "owls")
        awaitText("Can't reach the server. Is Tailscale connected?").assertIsDisplayed()

        // When / Then
        search.failure = null
        onNode(hasSetTextAction()).performTextReplacement("no such arc")
        awaitText("No arcs match.").assertIsDisplayed()
    }

    @Test
    fun testTheUsersOwnArcIsCheckedAndKeptIfItCantBeSaved() = runComposeUiTest {
        // Given: what was searched for becomes its name
        showBuilder()
        type("Search arcs and events…", "Favourites")
        click("Make your own arc called \"Favourites\"")
        awaitText("Make your own arc").assertIsDisplayed()

        // When: an image link that isn't one
        type("Image link (optional)", "nope")

        // Then
        await { viewModel.state.value.problem != null }
        awaitText(viewModel.state.value.problem!!).assertIsDisplayed()
        onNodeWithText("Add").assertIsNotEnabled()

        // When: put right, but the server can't be reached
        viewModel.updateImageUrl("")
        arcs.error = ApplicationError.Offline
        click("Add")

        // Then: still open with everything typed
        awaitText("Can't reach the server. Is Tailscale connected?").assertIsDisplayed()
        assertEquals(0, closes)
        assertEquals("Favourites", viewModel.state.value.name)

        // When
        click("Back")

        // Then
        awaitText("Add a story arc").assertIsDisplayed()
    }

    @Test
    fun testAnArcOnTheListIsEdited() = runComposeUiTest {
        // Given
        arcs.arcs.value = listOf(UserStoryArc(UserStoryArcId("mine"), "Favourites"))
        viewModel.startEditing(arcs.arcs.value.single())
        showBuilder()
        awaitText("Edit arc").assertIsDisplayed()

        // When
        type("Description (optional)", "The best ones")
        click("Save")

        // Then
        await { arcs.arcs.value.single().description == "The best ones" }
    }
}
