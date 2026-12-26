package com.guturner.longbox.ui.collecting

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.guturner.longbox.ui.LongboxRainbow
import com.guturner.longbox.ui.components.AddDividerColor
import com.guturner.longbox.ui.components.BigActionButtonSize
import com.guturner.longbox.ui.components.BigActionIconSize
import com.guturner.longbox.ui.components.ManualLookupColor
import com.guturner.longbox.ui.components.ScanColor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ComicBookCollectionFabsTest {

    /** Every button callback, in order. */
    private val calls = mutableListOf<String>()

    /** The icon itself; its description merges into its button, so it's found in the unmerged tree. */
    private fun ComposeUiTest.icon(description: String) = onNodeWithContentDescription(description, useUnmergedTree = true)

    /** The button around [icon]. */
    private fun ComposeUiTest.button(description: String) = icon(description).onParent()

    @Test
    fun testTheyStackDividerThenManualLookupThenScan() = runComposeUiTest {
        // Given
        setContent { ComicBookCollectionFabs(onAddDivider = { calls += "divider" }, onAddManually = { calls += "manual" }, onScan = { calls += "scan" }) }

        // When
        val divider = button("Add divider").getUnclippedBoundsInRoot()
        val manual = button("Manual UPC Lookup").getUnclippedBoundsInRoot()
        val scan = button("Scan").getUnclippedBoundsInRoot()

        // Then
        assertTrue(divider.bottom <= manual.top, "divider $divider should be above manual $manual")
        assertTrue(manual.bottom <= scan.top, "manual $manual should be above scan $scan")
        assertEquals(divider.right, scan.right)
    }

    @Test
    fun testInAShortWindowTheyStandInARow() = runComposeUiTest {
        // Given: a phone held sideways
        setContent {
            Box(Modifier.requiredHeight(360.dp)) { ComicBookCollectionFabs(onAddDivider = {}, onAddManually = {}, onScan = {}) }
        }

        // When
        val divider = button("Add divider").getUnclippedBoundsInRoot()
        val manual = button("Manual UPC Lookup").getUnclippedBoundsInRoot()
        val scan = button("Scan").getUnclippedBoundsInRoot()

        // Then
        assertTrue(divider.right <= manual.left && manual.right <= scan.left)
        assertEquals(divider.top, scan.top)
    }

    @Test
    fun testButtonsAreTenPercentSmallerThanALargeFab() = runComposeUiTest {
        // Given
        setContent { ComicBookCollectionFabs(onAddDivider = {}, onAddManually = {}, onScan = {}) }

        // Then
        assertEquals(86.dp, BigActionButtonSize)
        assertEquals(43.dp, BigActionIconSize)
        listOf("Add divider", "Manual UPC Lookup", "Scan").forEach { description ->
            button(description).assertWidthIsEqualTo(BigActionButtonSize)
            button(description).assertHeightIsEqualTo(BigActionButtonSize)
            icon(description).assertWidthIsEqualTo(BigActionIconSize)
            icon(description).assertHeightIsEqualTo(BigActionIconSize)
        }
    }

    @Test
    fun testTheyTakeTheRainbowsFirstThreeColors() {
        // Then: purple, blue, green
        assertEquals(LongboxRainbow.take(3), listOf(AddDividerColor, ManualLookupColor, ScanColor))
    }

    @Test
    fun testEachButtonCallsItsOwnCallback() = runComposeUiTest {
        // Given
        setContent { ComicBookCollectionFabs(onAddDivider = { calls += "divider" }, onAddManually = { calls += "manual" }, onScan = { calls += "scan" }) }

        // When
        onNodeWithContentDescription("Add divider").performClick()
        onNodeWithContentDescription("Manual UPC Lookup").performClick()
        onNodeWithContentDescription("Scan").performClick()

        // Then
        assertEquals(listOf("divider", "manual", "scan"), calls)
    }

    @Test
    fun testScanAloneWithoutADividerBox() = runComposeUiTest {
        // Given
        setContent { ComicBookCollectionFabs(onAddDivider = null, onAddManually = null, onScan = {}) }

        // Then
        onNodeWithContentDescription("Scan").assertIsDisplayed()
        onNodeWithContentDescription("Add divider").assertDoesNotExist()
        onNodeWithContentDescription("Manual UPC Lookup").assertDoesNotExist()
    }

    @Test
    fun testDividerAloneWithoutScan() = runComposeUiTest {
        // Given
        setContent { ComicBookCollectionFabs(onAddDivider = {}, onAddManually = null, onScan = null) }

        // Then
        onNodeWithContentDescription("Add divider").assertIsDisplayed()
        onNodeWithContentDescription("Scan").assertDoesNotExist()
    }
}
