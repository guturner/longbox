package com.guturner.longbox.ui.collecting

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** FEAT-35: Manual UPC Lookup is offered only inside a container. */
@OptIn(ExperimentalTestApi::class)
class ManualUpcLookupMenuTest {

    private val calls = mutableListOf<String>()

    private fun menu(inContainer: Boolean) = @Composable {
        ComicBookCollectionMenu(
            expanded = true,
            showStoryArcs = !inContainer,
            hasUnresolved = false,
            onDismiss = { calls += "dismiss" },
            onAddManually = { calls += "manual" },
            onBrowseArcs = { calls += "arcs" },
            onRemoveAllUnresolved = { calls += "unresolved" },
            showManualLookup = inContainer,
        )
    }

    @Test
    fun testNotOnShowAllComics() = runComposeUiTest {
        // Given
        setContent(menu(inContainer = false))

        // Then
        onNodeWithText("Manual UPC Lookup").assertDoesNotExist()
    }

    @Test
    fun testInsideAContainer() = runComposeUiTest {
        // Given
        setContent(menu(inContainer = true))

        // When
        onNodeWithText("Manual UPC Lookup").performClick()

        // Then
        assertEquals(listOf("dismiss", "manual"), calls)
    }
}
