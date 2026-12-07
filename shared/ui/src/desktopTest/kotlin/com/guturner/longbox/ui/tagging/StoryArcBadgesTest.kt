package com.guturner.longbox.ui.tagging

import androidx.compose.ui.graphics.Color
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.constants.UserStoryArcColor
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.ui.LongboxRainbow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** FEAT-33: arcs show as coloured dots on covers. */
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
    fun testUpToFiveDotsShow() {
        // When
        val (shown, more) = dotsFor(arcs(5))

        // Then
        assertEquals(5, shown.size)
        assertFalse(more)
    }

    @Test
    fun testMoreThanFiveDotsEndInAnEllipsis() {
        // When
        val (shown, more) = dotsFor(arcs(7))

        // Then
        assertEquals(arcs(5), shown)
        assertTrue(more)
    }
}
