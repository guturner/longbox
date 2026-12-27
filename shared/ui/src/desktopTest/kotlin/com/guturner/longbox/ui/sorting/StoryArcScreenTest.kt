package com.guturner.longbox.ui.sorting

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.usecases.LookupStoryArcInCatalogUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.presentation.sorting.views.StoryArcViewModel
import com.guturner.longbox.ui.FakeCatalog
import com.guturner.longbox.ui.FakePlatform
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.NOWHERE
import com.guturner.longbox.ui.awaitText
import com.guturner.longbox.ui.click
import com.guturner.longbox.ui.sorting.StoryArcScreen
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class StoryArcScreenTest {

    private val owls = StoryArc(StoryArcId(1), "Court of Owls", "Gotham's oldest secret.", null)
    private val zeroYear = StoryArc(StoryArcId(2, IntegrationId.COMICVINE), "Zero Year", null, null)
    private val catalog = FakeCatalog(arcs = listOf(owls, zeroYear))
    private var shownInLibrary = 0

    private fun ComposeUiTest.show(arc: StoryArc) = setContent {
        CompositionLocalProvider(LocalPlatform provides FakePlatform()) {
            StoryArcScreen(StoryArcViewModel(arc.id, LookupStoryArcInCatalogUseCase(catalog)), NOWHERE, onShowInLibrary = { shownInLibrary++ })
        }
    }

    @Test
    fun testTheArcAndTheWayToItsIssues() = runComposeUiTest {
        // Given
        show(owls)
        awaitText("Gotham's oldest secret.").assertIsDisplayed()
        onNodeWithText("Metron", substring = true).assertIsDisplayed()

        // When
        click("Show my issues in this event")

        // Then
        assertEquals(1, shownInLibrary)
    }

    @Test
    fun testAComicVineArcCreditsComicVine() = runComposeUiTest {
        // When
        show(zeroYear)

        // Then
        awaitText("No description yet.").assertIsDisplayed()
        onNodeWithText("Comic Vine", substring = true).assertIsDisplayed()
    }

    @Test
    fun testNeverOpenedBeforeAndNoSignal() = runComposeUiTest {
        // Given
        catalog.failure = ApplicationError.Offline

        // When
        show(owls)

        // Then
        awaitText("Can't reach the server. Is Tailscale connected?").assertIsDisplayed()
        onNodeWithText("Event").assertIsDisplayed()
    }
}
