package com.guturner.longbox.ui.logging

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.logging.entities.AppLoggerEntry
import com.guturner.longbox.ui.logging.LogViewerDialog
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class LogViewerDialogTest {

    @Test
    fun testEntriesShowNewestFirstWithTheirAge() = runComposeUiTest {
        // Given
        val entries = listOf(
            AppLoggerEntry(0, 'I', "Sync", "Started"),
            AppLoggerEntry(5 * 60_000, 'W', "API", "HTTP 502"),
            AppLoggerEntry(65 * 60_000, 'E', "API", "Network error"),
        )
        var closed = 0

        // When
        setContent { LogViewerDialog(entries, onDismiss = { closed++ }) }

        // Then
        onNodeWithText("App logs (3)").assertIsDisplayed()
        val tops = listOf("[API] Network error", "[API] HTTP 502", "[Sync] Started").map { onNodeWithText(it).getUnclippedBoundsInRoot().top }
        assertEquals(tops.sorted(), tops)
        listOf("just now", "1h ago").forEach { onAllNodesWithText(it)[0].assertIsDisplayed() }

        // When
        onNodeWithText("Close").performClick()

        // Then
        assertEquals(1, closed)
    }

    @Test
    fun testNothingLoggedYet() = runComposeUiTest {
        // When
        setContent { LogViewerDialog(emptyList(), onDismiss = {}) }

        // Then
        onNodeWithText("No log entries yet.").assertIsDisplayed()
    }
}
