package com.guturner.longbox.ui.logging

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.logging.constants.ApiCallAuth
import com.guturner.longbox.domain.logging.entities.AppLoggerEntry
import com.guturner.longbox.domain.logging.entities.LoggedApiCall
import com.guturner.longbox.domain.logging.entities.LoggedBody
import com.guturner.longbox.presentation.logging.views.LogEntryViewModel
import com.guturner.longbox.presentation.logging.views.LogsViewModel
import com.guturner.longbox.ui.FakePlatform
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.awaitText
import com.guturner.longbox.ui.logging.LogEntryScreen
import com.guturner.longbox.ui.logging.LogsScreen
import com.guturner.longbox.ui.navigation.NavigationActions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals

/** Settings → Debug Tools → Logs, and an entry opened from it (FEAT-12, #155). */
@OptIn(ExperimentalTestApi::class)
class LogsScreenTest {
    private val call = LoggedApiCall(
        "id-1",
        "POST",
        "https://longbox.test/api/v1/containers",
        durationMillis = 12,
        requestBody = LoggedBody("""{"name":"DC"}"""),
        auth = ApiCallAuth.BEARER,
        status = 502,
        responseBody = LoggedBody("""{"code":"upstream_error"}""", isTruncated = true),
    )
    private val log = MutableStateFlow(
        listOf(
            AppLoggerEntry(0, 'I', "Sync", "Started", id = 1),
            AppLoggerEntry(5 * MINUTE, 'E', "API", "HTTP 502", mapOf("status" to "502", "hint" to "Metron is down"), call, id = 2),
            AppLoggerEntry(65 * MINUTE, 'W', "API", "No answer", apiCall = call.copy(status = null, auth = ApiCallAuth.COOKIE, requestBody = null), id = 3),
        ),
    )
    private val navigation = NavigationActions(onBack = {}, onGoHome = {}, onOpenSettings = {}, onOpenMenuItem = {})
    private val opened = mutableListOf<Long>()

    private fun ComposeUiTest.showLogs() = setContent {
        CompositionLocalProvider(LocalPlatform provides FakePlatform()) {
            LogsScreen(LogsViewModel(log), navigation, nowMillis = { 65 * MINUTE }, onOpenEntry = { opened += it.id })
        }
    }

    private fun ComposeUiTest.showEntry(id: Long) = setContent {
        CompositionLocalProvider(LocalPlatform provides FakePlatform()) { LogEntryScreen(LogEntryViewModel(id, log), navigation) }
    }

    @Test
    fun testEntriesShowNewestFirstWithTheirLevelAgeAndHint() = runComposeUiTest {
        // When
        showLogs()

        // Then
        onNodeWithText("3 entries").assertIsDisplayed()
        val tops = listOf("[API] No answer", "[API] HTTP 502", "[Sync] Started").map { onNodeWithText(it).getUnclippedBoundsInRoot().top }
        assertEquals(tops.sorted(), tops)
        listOf("just now", "1h ago", "WARN", "ERROR", "INFO", "Metron is down").forEach { onAllNodesWithText(it, useUnmergedTree = true)[0].assertExists(it) }
    }

    @Test
    fun testTypingNarrowsTheRowsAndPickingOneOpensIt() = runComposeUiTest {
        // Given
        showLogs()

        // When
        onNodeWithText("Type to search").performTextInput("metron")

        // Then
        awaitText("1 of 3 entries")
        onNodeWithText("[Sync] Started").assertDoesNotExist()
        onNodeWithText("[API] HTTP 502").performClick()
        assertEquals(listOf(2L), opened)

        // When: nothing matches, then the search is cleared
        onNodeWithText("metron").performTextInput("zzz")
        awaitText("No entries match")
        onNodeWithContentDescription("Clear search").performClick()

        // Then
        awaitText("3 entries")
    }

    @Test
    fun testNothingLoggedYet() = runComposeUiTest {
        // Given
        log.value = emptyList()

        // When
        showLogs()

        // Then
        onNodeWithText("No log entries yet.").assertIsDisplayed()
    }

    @Test
    fun testAnEntryAboutARequestShowsItsCurlAndBothBodies() = runComposeUiTest {
        // When
        showEntry(2)

        // Then
        onNodeWithText("ERROR · API").assertExists()
        onNodeWithText("Metron is down").assertExists()
        onNodeWithText("curl -i -X POST", substring = true).assertExists()
        onNodeWithText("LONGBOX_TOKEN to an access token", substring = true).assertExists()
        onNodeWithText("{\n  \"name\": \"DC\"\n}").assertExists()
        onNodeWithText("{\n  \"code\": \"upstream_error\"\n}").assertExists()
        onNodeWithText("Only the start of it is kept.").assertExists()
        listOf("Copy curl", "Copy request body", "Copy response body").forEach { onNodeWithText(it).performClick() }
    }

    @Test
    fun testARequestNobodyAnsweredHasNoResponse() = runComposeUiTest {
        // When
        showEntry(3)

        // Then
        onNodeWithText("Request body: none").assertExists()
        onNodeWithText("No response").assertExists()
        onNodeWithText("LONGBOX_COOKIE to the browser's cookies", substring = true).assertExists()
    }

    @Test
    fun testAnyOtherEntryJustShowsItsDetails() = runComposeUiTest {
        // When
        showEntry(1)

        // Then
        onNodeWithText("Started").assertExists()
        onNodeWithText("1970-01-01T00:00:00Z").assertExists()
        onNodeWithText("Copy curl").assertDoesNotExist()
    }

    @Test
    fun testAnEntryTheLogHasDropped() = runComposeUiTest {
        // When
        showEntry(99)

        // Then
        onNodeWithText("This entry is no longer in the log.").assertExists()
    }

    private companion object {
        const val MINUTE = 60_000L
    }
}
