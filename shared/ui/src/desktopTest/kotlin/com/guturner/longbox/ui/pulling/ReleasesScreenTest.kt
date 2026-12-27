package com.guturner.longbox.ui.pulling

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.pulling.usecases.StreamWeeklyReleasesUseCase
import com.guturner.longbox.presentation.pulling.views.ComicBookReleaseWeekViewModel
import com.guturner.longbox.ui.FakeCatalog
import com.guturner.longbox.ui.FakeLibrary
import com.guturner.longbox.ui.FakePlatform
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.NOWHERE
import com.guturner.longbox.ui.awaitText
import com.guturner.longbox.ui.click
import com.guturner.longbox.ui.components.CoverSize
import com.guturner.longbox.ui.copyOf
import com.guturner.longbox.ui.issue
import com.guturner.longbox.ui.pulling.ReleasesScreen
import kotlin.test.Test
import kotlin.test.assertEquals

/** New Releases with a real view model, over a catalog that can fail one publisher or all of them. */
@OptIn(ExperimentalTestApi::class)
class ReleasesScreenTest {

    private val batman = issue("Batman", 150)
    private val saga = issue("Saga", 70, publisher = "Image Comics")
    private val catalog = FakeCatalog(issues = listOf(batman, saga))
    private val library = FakeLibrary(listOf(copyOf(batman)))
    private val opened = mutableListOf<ComicBookId>()

    private fun ComposeUiTest.showReleases() {
        val viewModel = ComicBookReleaseWeekViewModel(
            StreamWeeklyReleasesUseCase(catalog),
            library,
            { CalendarDate(2024, 10, 2) },
            publishers = setOf("DC Comics", "Image Comics"),
        )
        setContent {
            CompositionLocalProvider(LocalPlatform provides FakePlatform()) {
                ReleasesScreen(viewModel, NOWHERE, CoverSize.SMALL, onOpenComic = { opened += it })
            }
        }
    }

    @Test
    fun testTheWeeksComicsSayWhichAreOwnedAndOpen() = runComposeUiTest {
        // Given
        showReleases()
        awaitText("Saga", substring = true)
        awaitText("Owned")

        // Then: only Batman is in the library
        onAllNodesWithText("Owned").assertCountEquals(1)

        // When
        onNodeWithText("#70").performClick()

        // Then
        assertEquals(listOf(saga.id), opened)
    }

    @Test
    fun testAPublisherThatCouldntBeLoadedIsNamedAndTriedAgain() = runComposeUiTest {
        // Given
        catalog.failingPublishers = setOf("Image Comics")
        showReleases()

        // Then: the rest still show
        awaitText("Couldn't load Image Comics.").assertIsDisplayed()
        onNodeWithText("#150").assertIsDisplayed()
        onNodeWithText("#70").assertDoesNotExist()

        // When
        catalog.failingPublishers = emptySet()
        click("Retry")

        // Then
        awaitText("#70").assertIsDisplayed()
        onNodeWithText("Couldn't load", substring = true).assertDoesNotExist()
    }

    @Test
    fun testWithNoSignalItSaysWhatsNeeded() = runComposeUiTest {
        // Given
        catalog.failure = ApplicationError.Offline

        // When
        showReleases()

        // Then
        awaitText("New releases need the home server.", substring = true).assertIsDisplayed()
    }

    @Test
    fun testAWeekWithNothingInIt() = runComposeUiTest {
        // Given
        catalog.issues = emptyList()

        // When
        showReleases()

        // Then
        awaitText("No releases this week from the checked publishers.").assertIsDisplayed()
    }
}
