package com.guturner.longbox.ui.tagging

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.constants.UserStoryArcColor
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.ui.LongboxRainbow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** FEAT-33 / FIX-75: arcs show on covers by colour and name. */
@OptIn(ExperimentalTestApi::class)
class StoryArcBadgesTest {

    private fun arcs(count: Int) = (1..count).map { UserStoryArc(UserStoryArcId("a$it"), "Arc $it") }

    @Test
    fun testEachColourIsItsRainbowColour() {
        // Then: the colours follow the rainbow's order
        assertEquals(LongboxRainbow, UserStoryArcColor.entries.map(::storyArcColor))
        assertEquals(Color(0xFFFF514F), storyArcColor(UserStoryArcColor.RED))
    }

    @Test
    fun testAnArcWithNoColourIsGrey() {
        // Then
        assertEquals(Color(0xFFB0B4C0), storyArcColor(null))
    }

    @Test
    fun testUpToThreeArcsAreNamed() {
        // When
        val (shown, more) = badgesFor(arcs(3))

        // Then
        assertEquals(arcs(3), shown)
        assertEquals(0, more)
    }

    @Test
    fun testMoreThanThreeArcsAreCounted() {
        // When
        val (shown, more) = badgesFor(arcs(7))

        // Then
        assertEquals(arcs(3), shown)
        assertEquals(4, more)
    }

    @Test
    fun testTheBadgeShowsEachArcsName() = runComposeUiTest {
        // Given
        setContent { StoryArcBadges(arcs(2)) }

        // Then: names, not just dots (FIX-75)
        onNodeWithContentDescription("In Arc 1, Arc 2").assertIsDisplayed()
        onNodeWithText("Arc 1").assertDoesNotExist() // what a screen reader sees: read once, via the description
    }

    @Test
    fun testALongNameIsCutShortToFitTheCover() = runComposeUiTest {
        // Given: a name far wider than a cover
        val long = UserStoryArc(UserStoryArcId("long"), "Crisis on Infinite Earths: The Absolutely Complete Collected Edition")
        setContent { Box(Modifier.width(120.dp)) { StoryArcBadges(listOf(long)) } }

        // Then: the badge stays within the cover
        val width = onNodeWithContentDescription("In ${long.name}").fetchSemanticsNode().size.width
        assertTrue(width <= with(density) { 120.dp.roundToPx() })
    }

    @Test
    fun testExtraArcsShowAsACount() = runComposeUiTest {
        // Given
        setContent { StoryArcBadges(arcs(5)) }

        // Then: the full list is still in the description
        onNodeWithContentDescription("In Arc 1, Arc 2, Arc 3, Arc 4, Arc 5").assertIsDisplayed()
    }

    @Test
    fun testAnArcWithAnAliasShowsByIt() = runComposeUiTest {
        // Given: the user's own name for Knightfall (FEAT-46)
        setContent { StoryArcBadges(listOf(UserStoryArc(UserStoryArcId("k"), "Knightfall", alias = "Bane Saga"))) }

        // Then
        onNodeWithContentDescription("In Bane Saga").assertIsDisplayed()
    }
}
