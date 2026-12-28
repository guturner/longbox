package com.guturner.longbox.ui.tasking

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.AsyncTaskId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.session.entities.SyncState
import com.guturner.longbox.domain.session.repositories.SyncRepository
import com.guturner.longbox.domain.tasking.constants.AsyncTaskKind
import com.guturner.longbox.domain.tasking.constants.AsyncTaskOutcome
import com.guturner.longbox.domain.tasking.constants.AsyncTaskStatus
import com.guturner.longbox.domain.tasking.entities.AsyncTask
import com.guturner.longbox.domain.tasking.entities.AsyncTaskProgress
import com.guturner.longbox.domain.tasking.entities.AsyncTaskSummary
import com.guturner.longbox.domain.tasking.entities.FinishedAsyncTask
import com.guturner.longbox.domain.tasking.repositories.AsyncTaskHistoryRepository
import com.guturner.longbox.domain.tasking.repositories.AsyncTaskRepository
import com.guturner.longbox.presentation.tasking.views.TasksViewModel
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.PlatformServices
import com.guturner.longbox.ui.ScannerContent
import com.guturner.longbox.ui.navigation.NavigationActions
import com.guturner.longbox.ui.tasking.TasksScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlin.test.Test
import kotlin.test.assertEquals

/** FEAT-52: a line for every task, with its buttons. */
@OptIn(ExperimentalTestApi::class)
class TasksScreenTest {

    /** A task that does as it's told: paused, resumed, or gone. */
    private inner class FakeTask(override val summary: AsyncTaskSummary) : AsyncTask {
        override suspend fun pause() = refusal?.let { Result.Failure(it) } ?: change { FakeTask(summary.copy(status = AsyncTaskStatus.PAUSED)) }

        override suspend fun resume() = change { FakeTask(summary.copy(status = AsyncTaskStatus.RUNNING)) }

        override suspend fun stop() = change { null }

        private fun change(to: () -> AsyncTask?): Result<Unit> {
            tasks.all.update { all -> all.mapNotNull { if (it.summary.id == summary.id) to() else it } }
            return Result.Success(Unit)
        }
    }

    /** Why tasks won't pause; null when they will. */
    private var refusal: ApplicationError? = null

    private val tasks = object : AsyncTaskRepository {
        val all = MutableStateFlow(emptyList<AsyncTask>())

        override fun observeTasks() = all
    }

    private val history = object : AsyncTaskHistoryRepository {
        val all = MutableStateFlow(emptyList<FinishedAsyncTask>())

        override fun observeFinishedTasks() = all

        override fun recordFinishedTask(
            task: AsyncTaskSummary,
            outcome: AsyncTaskOutcome,
        ) = Unit

        override fun clearFinishedTasks() {
            all.value = emptyList()
        }
    }

    private val sync = object : SyncRepository {
        override val state = MutableStateFlow(SyncState(isServerReachable = true, pendingChanges = 0, lastSyncedAtEpochMillis = 0))

        override suspend fun syncNow(): Result<Unit> = Result.Success(Unit)
    }

    private val platform = object : PlatformServices {
        override suspend fun openSignIn(pageFor: suspend (returnTo: String) -> String?): String? = null

        override val scanner: ScannerContent? = null
    }

    private fun ComposeUiTest.showTasks(vararg shown: AsyncTaskSummary) {
        tasks.all.value = shown.map { FakeTask(it) }
        val viewModel = TasksViewModel(tasks, history, sync)
        setContent {
            CompositionLocalProvider(LocalPlatform provides platform) {
                TasksScreen(viewModel, NavigationActions(onBack = {}, onGoHome = {}, onOpenSettings = {}, onOpenMenuItem = {}), nowMillis = { 120_000 })
            }
        }
    }

    private fun ComposeUiTest.awaitText(text: String) = waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun ComposeUiTest.awaitNoText(text: String) = waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty() }

    private val syncTask = AsyncTaskSummary(AsyncTaskId("sync"), AsyncTaskKind.SYNC_LIBRARY, status = AsyncTaskStatus.RUNNING)
    private val scan = AsyncTaskSummary(AsyncTaskId("scan"), AsyncTaskKind.ADD_SCAN, "759606095582 00111")

    @Test
    fun testATaskIsPausedResumedAndStopped() = runComposeUiTest {
        // Given
        showTasks(syncTask)
        awaitText("Sync library")

        // When / Then
        onNodeWithContentDescription("Pause Sync library").performClick()
        awaitText("Paused")
        onNodeWithContentDescription("Resume Sync library").performClick()
        awaitText("Running")
        onNodeWithContentDescription("Stop Sync library").performClick()
        awaitNoText("Sync library")
    }

    @Test
    fun testStoppingAScanAsksFirst() = runComposeUiTest {
        // Given
        showTasks(scan)
        awaitText("Add scan 759606095582 00111")

        // When: kept
        onNodeWithContentDescription("Stop Add scan 759606095582 00111").performClick()
        onNodeWithText("won't be added", substring = true).assertIsDisplayed()
        onNodeWithText("Keep").performClick()

        // Then
        assertEquals(1, tasks.all.value.size)

        // When: stopped
        onNodeWithContentDescription("Stop Add scan 759606095582 00111").performClick()
        onNodeWithText("Stop").performClick()

        // Then
        waitUntil(timeoutMillis = 5_000) { tasks.all.value.isEmpty() }
    }

    @Test
    fun testATaskTooFarAlongCantBeStopped() = runComposeUiTest {
        // Given
        showTasks(scan.copy(canStop = false))
        awaitText("Add scan 759606095582 00111")

        // Then
        onNodeWithContentDescription("Stop Add scan 759606095582 00111").assertIsNotEnabled()
    }

    @Test
    fun testFinishedTasksAreClearedLeavingNothing() = runComposeUiTest {
        // Given
        history.all.value = listOf(FinishedAsyncTask(scan, AsyncTaskOutcome.DONE, 0))
        showTasks()
        awaitText("Done · 2m ago")

        // When
        onNodeWithText("Clear").performClick()

        // Then
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Nothing is running.", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        awaitNoText("Finished")
    }

    @Test
    fun testATaskThatWontPauseSaysWhy() = runComposeUiTest {
        // Given: a lookup, which the server does, and the server can't be reached
        showTasks(syncTask.copy(progress = AsyncTaskProgress(1, 2)))
        awaitText("Sync library")
        refusal = ApplicationError.Offline

        // When
        onNodeWithContentDescription("Pause Sync library").performClick()

        // Then
        awaitText("Can't reach the server. Is Tailscale connected?")
        onNodeWithContentDescription("Pause Sync library").assertIsDisplayed()
    }
}
