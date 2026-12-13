package com.guturner.longbox.ui.tagging

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.presentation.tagging.states.ArcAttachment
import com.guturner.longbox.presentation.tagging.states.UserStoryArcChoice
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** FEAT-33 / FIX-97: attaching arcs to comics, with new arcs made on the arcs page. */
@OptIn(ExperimentalTestApi::class)
class UserStoryArcSheetTest {

    private val knightfall = UserStoryArc(UserStoryArcId("k"), "Knightfall", catalogId = StoryArcId(42))
    private val readingOrder = UserStoryArc(UserStoryArcId("r"), "Reading order")

    private val choices = listOf(
        UserStoryArcChoice(knightfall, ArcAttachment.ALL),
        UserStoryArcChoice(readingOrder, ArcAttachment.NONE),
    )

    private val toggled = mutableListOf<UserStoryArc>()
    private var newArcTaps = 0

    @Test
    fun testNewArcGoesToTheArcsPage() = runComposeUiTest {
        // Given
        setContent { UserStoryArcSheetContent("Arcs for this copy", choices, emptySet(), { toggled += it }, { newArcTaps++ }) }

        // When
        onNodeWithText("+ New arc").performClick()

        // Then: no name field to fill in here; the arcs page does that
        assertEquals(1, newArcTaps)
        assertEquals(0, onAllNodesWithTextCount("New arc's name"))
        assertTrue(toggled.isEmpty())
    }

    @Test
    fun testTheArcsPageIsTheOnlyWayOut() = runComposeUiTest {
        // Given
        setContent { UserStoryArcSheetContent("Arcs for this copy", choices, emptySet(), { toggled += it }, { newArcTaps++ }) }

        // Then: the old catalog button is folded into + New arc
        assertEquals(0, onAllNodesWithTextCount("Find catalog arcs…"))
    }

    @Test
    fun testTappingAnArcTogglesIt() = runComposeUiTest {
        // Given
        setContent { UserStoryArcSheetContent("Arcs for this copy", choices, emptySet(), { toggled += it }, { newArcTaps++ }) }

        // When
        onNodeWithText("Reading order").performClick()

        // Then
        assertEquals(listOf(readingOrder), toggled)
        assertEquals(0, newArcTaps)
    }

    @Test
    fun testCatalogArcsSayWhereTheyreFrom() = runComposeUiTest {
        // Given
        setContent { UserStoryArcSheetContent("Arcs for this copy", choices, emptySet(), { toggled += it }, { newArcTaps++ }) }

        // Then
        onNodeWithText("Arcs for this copy").assertIsDisplayed()
        onNodeWithText("${knightfall.catalogId!!.source.displayName} arc").assertIsDisplayed()
    }

    @Test
    fun testABusyArcCantBeTappedAgain() = runComposeUiTest {
        // Given
        setContent { UserStoryArcSheetContent("Arcs for this copy", choices, setOf(readingOrder.id), { toggled += it }, { newArcTaps++ }) }

        // When
        onNodeWithText("Reading order").performClick()

        // Then
        assertTrue(toggled.isEmpty())
    }

    @Test
    fun testAnEmptyListPointsToNewArc() = runComposeUiTest {
        // Given
        setContent { UserStoryArcSheetContent("Arcs for this copy", emptyList(), emptySet(), { toggled += it }, { newArcTaps++ }) }

        // Then
        onNodeWithText("Your arcs list is empty. Tap + New arc to add one from the catalog or make your own.").assertIsDisplayed()
        onNodeWithText("+ New arc").assertIsDisplayed()
    }

    private fun ComposeUiTest.onAllNodesWithTextCount(text: String) = onAllNodes(hasText(text)).fetchSemanticsNodes().size
}
