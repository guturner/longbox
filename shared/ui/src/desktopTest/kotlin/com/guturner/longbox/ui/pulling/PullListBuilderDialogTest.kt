package com.guturner.longbox.ui.pulling

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.pulling.entities.SeriesExclusion
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.UiMessage
import com.guturner.longbox.presentation.pulling.states.PullListBuilderState
import com.guturner.longbox.presentation.pulling.states.PullListBuilderStep
import com.guturner.longbox.presentation.pulling.states.PullListEntryKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class PullListBuilderDialogTest {

    private val image = ComicBookPublisher(PublisherId(7), "Image")
    private val saga = ComicBookSeriesSummary(ComicBookSeriesId(500), "Saga (2012)", image, yearBegan = 2012)
    private val savageDragon = ComicBookSeriesSummary(ComicBookSeriesId(501), "Savage Dragon (1993)", image, yearBegan = 1993)

    /** Every action the dialog asked for, in order. */
    private val calls = mutableListOf<Any>()
    private var saveSucceeds = true
    private var dismissed = false

    private val actions = PullListBuilderActions(
        onChooseKind = { calls += it },
        onQueryChange = { calls += "query:$it" },
        onSelectPublisher = { calls += it },
        onSelectSeries = { calls += it },
        onFromIssueChange = { calls += "from:$it" },
        onToIssueChange = { calls += "to:$it" },
        onExclusionQueryChange = { calls += "exclusionQuery:$it" },
        onToggleExclusion = { calls += "toggle:${it.id.value}" },
        onBack = { calls += "back" },
        onSave = {
            calls += "save"
            saveSucceeds
        },
    )

    private val rangeStep = PullListBuilderState(step = PullListBuilderStep.ISSUE_RANGE, kind = PullListEntryKind.TITLE, selectedSeries = saga)
    private val exclusionsStep = PullListBuilderState(
        step = PullListBuilderStep.EXCLUSIONS,
        selectedPublisher = image,
        exclusionResults = Loadable.Ready(listOf(saga, savageDragon)),
    )

    @Test
    fun testStepOneSwitchesBetweenPublisherAndTitle() = runComposeUiTest {
        // Given
        setContent { PullListBuilderDialog(PullListBuilderState(), actions, onDismiss = { dismissed = true }) }

        // When
        onNodeWithText("Title").performClick()
        onNodeWithText("Search publishers…").performTextInput("ima")

        // Then
        onNodeWithText("Add to pull list").assertIsDisplayed()
        assertEquals(listOf<Any>(PullListEntryKind.TITLE, "query:ima"), calls)
    }

    @Test
    fun testStepOneOffersTheCollectionBeforeTyping() = runComposeUiTest {
        // Given
        setContent { PullListBuilderDialog(PullListBuilderState(suggestedPublishers = listOf(image)), actions, onDismiss = {}) }

        // When
        onNodeWithText("From your collection").assertIsDisplayed()
        onNodeWithText("Image").performClick()

        // Then
        assertEquals(listOf<Any>(image), calls)
    }

    @Test
    fun testStepOneAsksForMoreLettersWithNothingToSuggest() = runComposeUiTest {
        // When
        setContent { PullListBuilderDialog(PullListBuilderState(query = "i"), actions, onDismiss = {}) }

        // Then
        onNodeWithText("Type at least 2 letters to search Metron.").assertIsDisplayed()
    }

    @Test
    fun testStepOneShowsTitleResultsWithTheirPublisher() = runComposeUiTest {
        // Given
        val state = PullListBuilderState(kind = PullListEntryKind.TITLE, query = "saga", seriesResults = Loadable.Ready(listOf(saga)))
        setContent { PullListBuilderDialog(state, actions, onDismiss = {}) }

        // When
        onNodeWithText("Saga (2012)").performClick()

        // Then
        onNodeWithText("Image").assertIsDisplayed()
        assertEquals(listOf<Any>(saga), calls)
    }

    @Test
    fun testStepOneShowsSearchProgressAndProblems() = runComposeUiTest {
        // Given
        var state by mutableStateOf(PullListBuilderState(query = "image", publisherResults = Loadable.Loading))
        setContent { PullListBuilderDialog(state, actions, onDismiss = {}) }

        // Then
        onNodeWithText("Searching…").assertIsDisplayed()

        // When
        state = state.copy(publisherResults = Loadable.Failed(UiMessage("Can't reach the home server.")))

        // Then
        onNodeWithText("Can't reach the home server.").assertIsDisplayed()

        // When
        state = state.copy(publisherResults = Loadable.Ready(emptyList()))

        // Then
        onNodeWithText("No publishers match.").assertIsDisplayed()
    }

    @Test
    fun testCancelClosesTheDialog() = runComposeUiTest {
        // Given
        setContent { PullListBuilderDialog(PullListBuilderState(), actions, onDismiss = { dismissed = true }) }

        // When
        onNodeWithText("Cancel").performClick()

        // Then
        assertTrue(dismissed)
    }

    @Test
    fun testIssueRangeStepAddsAndCloses() = runComposeUiTest {
        // Given
        setContent { PullListBuilderDialog(rangeStep.copy(fromIssue = "55"), actions, onDismiss = { dismissed = true }) }

        // When
        onNodeWithText("Adds: Saga (2012) (Image) · #55 onward").assertIsDisplayed()
        onNodeWithText("Add").assertIsEnabled().performClick()

        // Then
        assertEquals(listOf<Any>("save"), calls)
        assertTrue(dismissed)
    }

    @Test
    fun testIssueRangeStepStaysOpenWhenSavingIsRefused() = runComposeUiTest {
        // Given
        saveSucceeds = false
        setContent { PullListBuilderDialog(rangeStep, actions, onDismiss = { dismissed = true }) }

        // When
        onNodeWithText("Add").performClick()

        // Then
        assertEquals(listOf<Any>("save"), calls)
        assertEquals(false, dismissed)
    }

    @Test
    fun testIssueRangeStepPassesTypedBoundsOn() = runComposeUiTest {
        // Given: state that follows what's typed, as the view model's does
        var state by mutableStateOf(rangeStep)
        val typing = PullListBuilderActions(
            onFromIssueChange = { state = state.copy(fromIssue = it) },
            onToIssueChange = { state = state.copy(toIssue = it) },
        )
        setContent { PullListBuilderDialog(state, typing, onDismiss = {}) }

        // When
        onNodeWithText("From issue").performTextInput("1")
        onNodeWithText("To issue").performTextInput("12")

        // Then
        assertEquals("1", state.fromIssue)
        assertEquals("12", state.toIssue)
        onNodeWithText("Adds: Saga (2012) (Image) · #1–#12").assertIsDisplayed()
    }

    @Test
    fun testBackwardsRangeExplainsItselfAndCannotBeAdded() = runComposeUiTest {
        // Given
        setContent { PullListBuilderDialog(rangeStep.copy(fromIssue = "12", toIssue = "1"), actions, onDismiss = {}) }

        // Then
        onNodeWithText("The first issue has to come before the last.").assertIsDisplayed()
        onNodeWithText("Add").assertIsNotEnabled()
    }

    @Test
    fun testBackReturnsToStepOne() = runComposeUiTest {
        // Given
        setContent { PullListBuilderDialog(rangeStep, actions, onDismiss = { dismissed = true }) }

        // When
        onNodeWithText("Back").performClick()

        // Then
        assertEquals(listOf<Any>("back"), calls)
        assertEquals(false, dismissed)
    }

    @Test
    fun testExclusionsStepTogglesTitles() = runComposeUiTest {
        // Given
        setContent { PullListBuilderDialog(exclusionsStep, actions, onDismiss = {}) }

        // When
        onNodeWithText("Saga (2012)").performClick()
        onNodeWithText("Filter Image titles…").performTextInput("sav")

        // Then
        onNodeWithText("Adds: Image").assertIsDisplayed()
        assertEquals(listOf<Any>("toggle:500", "exclusionQuery:sav"), calls)
    }

    @Test
    fun testExcludedTitlesShowAsChipsThatPutThemBack() = runComposeUiTest {
        // Given
        val state = exclusionsStep.copy(
            exclusionResults = Loadable.Ready(listOf(savageDragon)),
            excludedSeries = listOf(SeriesExclusion(ComicBookSeriesId(500), "Saga (2012)")),
        )
        setContent { PullListBuilderDialog(state, actions, onDismiss = {}) }

        // When
        onNodeWithContentDescription("Include Saga (2012)").performClick()

        // Then
        onNodeWithText("Adds: Image · except Saga (2012)").assertIsDisplayed()
        assertEquals(listOf<Any>("toggle:500"), calls)
    }
}
