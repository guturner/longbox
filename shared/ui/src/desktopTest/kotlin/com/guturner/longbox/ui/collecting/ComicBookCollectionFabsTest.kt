package com.guturner.longbox.ui.collecting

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
    fun testDividerSitsAboveScan() = runComposeUiTest {
        // Given
        setContent { ComicBookCollectionFabs(onAddDivider = { calls += "divider" }, onScan = { calls += "scan" }) }

        // When
        val divider = button("Add divider").getUnclippedBoundsInRoot()
        val scan = button("Scan").getUnclippedBoundsInRoot()

        // Then
        assertTrue(divider.bottom <= scan.top, "divider $divider should be above scan $scan")
        assertEquals(divider.right, scan.right)
    }

    @Test
    fun testButtonsAreTenPercentSmallerThanALargeFab() = runComposeUiTest {
        // Given
        setContent { ComicBookCollectionFabs(onAddDivider = {}, onScan = {}) }

        // Then
        assertEquals(86.dp, CollectionFabSize)
        assertEquals(43.dp, CollectionFabIconSize)
        listOf("Add divider", "Scan").forEach { description ->
            button(description).assertWidthIsEqualTo(CollectionFabSize)
            button(description).assertHeightIsEqualTo(CollectionFabSize)
            icon(description).assertWidthIsEqualTo(CollectionFabIconSize)
            icon(description).assertHeightIsEqualTo(CollectionFabIconSize)
        }
    }

    @Test
    fun testEachButtonCallsItsOwnCallback() = runComposeUiTest {
        // Given
        setContent { ComicBookCollectionFabs(onAddDivider = { calls += "divider" }, onScan = { calls += "scan" }) }

        // When
        onNodeWithContentDescription("Add divider").performClick()
        onNodeWithContentDescription("Scan").performClick()

        // Then
        assertEquals(listOf("divider", "scan"), calls)
    }

    @Test
    fun testScanAloneWithoutADividerBox() = runComposeUiTest {
        // Given
        setContent { ComicBookCollectionFabs(onAddDivider = null, onScan = {}) }

        // Then
        onNodeWithContentDescription("Scan").assertIsDisplayed()
        onNodeWithContentDescription("Add divider").assertDoesNotExist()
    }

    @Test
    fun testDividerAloneWithoutScan() = runComposeUiTest {
        // Given
        setContent { ComicBookCollectionFabs(onAddDivider = {}, onScan = null) }

        // Then
        onNodeWithContentDescription("Add divider").assertIsDisplayed()
        onNodeWithContentDescription("Scan").assertDoesNotExist()
    }
}
