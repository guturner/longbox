package com.guturner.longbox.presentation.tasking.views

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.AsyncTaskId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.session.entities.SyncState
import com.guturner.longbox.domain.tasking.constants.AsyncTaskKind
import com.guturner.longbox.domain.tasking.constants.AsyncTaskOutcome
import com.guturner.longbox.domain.tasking.constants.AsyncTaskStatus
import com.guturner.longbox.domain.tasking.entities.AsyncTask
import com.guturner.longbox.domain.tasking.entities.AsyncTaskProgress
import com.guturner.longbox.domain.tasking.entities.AsyncTaskSummary
import com.guturner.longbox.domain.tasking.entities.FinishedAsyncTask
import com.guturner.longbox.domain.tasking.repositories.AsyncTaskHistoryRepository
import com.guturner.longbox.domain.tasking.repositories.AsyncTaskRepository
import com.guturner.longbox.presentation.MockSyncRepository
import com.guturner.longbox.presentation.common.toUiMessage
import com.guturner.longbox.presentation.tasking.states.FinishedTaskLine
import com.guturner.longbox.presentation.tasking.states.TaskLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** FEAT-52: the Tasks screen's lines and buttons. */
@OptIn(ExperimentalCoroutinesApi::class)
class TasksViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val asked = mutableListOf<String>()
    private var answer: Result<Unit> = Result.Success(Unit)

    private inner class FakeTask(override val summary: AsyncTaskSummary) : AsyncTask {
        override suspend fun pause() = answer("pause")

        override suspend fun resume() = answer("resume")

        override suspend fun stop() = answer("stop")

        private fun answer(action: String): Result<Unit> {
            asked += "$action ${summary.id.value}"
            return answer
        }
    }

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
    private val sync = MockSyncRepository()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun summary(
        kind: AsyncTaskKind,
        subject: String? = null,
        status: AsyncTaskStatus = AsyncTaskStatus.WAITING,
        progress: AsyncTaskProgress? = null,
    ) = AsyncTaskSummary(AsyncTaskId("t"), kind, subject, status, progress)

    private fun TestScope.watched() = TasksViewModel(tasks, history, sync).also { viewModel -> backgroundScope.launch { viewModel.state.collect {} } }

    @Test
    fun testTheButtonsReachTheTaskAndAFailureIsShownOnce() = runTest(dispatcher) {
        // Given
        tasks.all.value = listOf(FakeTask(summary(AsyncTaskKind.ADD_SCAN)))
        val viewModel = watched()

        // When
        viewModel.pause(AsyncTaskId("t"))
        viewModel.resume(AsyncTaskId("t"))
        answer = Result.Failure(ApplicationError.Offline)
        viewModel.stop(AsyncTaskId("t"))

        // Then
        assertEquals(listOf("pause t", "resume t", "stop t"), asked)
        assertEquals(ApplicationError.Offline.toUiMessage(), viewModel.state.value.message)

        // When
        viewModel.dismissMessage()

        // Then
        assertNull(viewModel.state.value.message)
    }

    @Test
    fun testFinishedTasksAreListedUntilCleared() = runTest(dispatcher) {
        // Given
        history.all.value = listOf(
            FinishedAsyncTask(summary(AsyncTaskKind.LOOK_UP_COMIC, "759606095582 00111"), AsyncTaskOutcome.FAILED, 7),
            FinishedAsyncTask(summary(AsyncTaskKind.SYNC_LIBRARY), AsyncTaskOutcome.STOPPED, 6),
        )
        val viewModel = watched()

        // Then
        assertEquals(
            listOf(
                FinishedTaskLine(AsyncTaskId("t"), "Look up 759606095582 00111", "Not in catalog", hasFailed = true, finishedAtEpochMillis = 7),
                FinishedTaskLine(AsyncTaskId("t"), "Sync library", "Stopped", hasFailed = false, finishedAtEpochMillis = 6),
            ),
            viewModel.state.value.finished,
        )

        // When
        viewModel.clearFinished()

        // Then
        assertTrue(viewModel.state.value.finished.isEmpty())
    }

    @Test
    fun testEachKindSaysWhatItDoes() {
        // Given
        val home = SyncState(isServerReachable = true, pendingChanges = 0, lastSyncedAtEpochMillis = 0)
        val titles = listOf(
            summary(AsyncTaskKind.ADD_SCAN, "759606095582") to "Add scan 759606095582",
            summary(AsyncTaskKind.REMOVE_COMIC, "Batman #1") to "Remove Batman #1",
            summary(AsyncTaskKind.REMOVE_COMIC) to "Remove a comic",
            summary(AsyncTaskKind.SYNC_PULL_LIST, "2 changes") to "Sync pull list · 2 changes",
            summary(AsyncTaskKind.SAVE_SHELF_LAYOUT) to "Save shelf layout",
            summary(AsyncTaskKind.MOVE_COMICS, "Long Box 1", progress = AsyncTaskProgress(0, 12)) to "Move 12 comics to Long Box 1",
            summary(AsyncTaskKind.MOVE_COMICS, progress = AsyncTaskProgress(0, 1)) to "Move 1 comic to a container",
        )

        for ((task, title) in titles) {
            // When
            val line = TaskLine.of(task, home)

            // Then
            assertEquals(title, line.title)
        }
    }

    @Test
    fun testTheStatusSaysWhatATaskWaitsFor() {
        // Given
        val home = SyncState(isServerReachable = true, pendingChanges = 1, lastSyncedAtEpochMillis = 0)
        val away = home.copy(isServerReachable = false)
        val paused = home.copy(isPaused = true)
        val halfway = AsyncTaskProgress(1, 2)
        val statuses = listOf(
            (summary(AsyncTaskKind.ADD_SCAN) to home) to "Waiting",
            (summary(AsyncTaskKind.ADD_SCAN) to away) to "Waiting for the server",
            (summary(AsyncTaskKind.ADD_SCAN) to paused) to "Waiting for library sync, which is paused",
            (summary(AsyncTaskKind.LOOK_UP_COMIC) to away) to "Waiting for the catalog",
            (summary(AsyncTaskKind.SYNC_LIBRARY, status = AsyncTaskStatus.RUNNING) to home) to "Running",
            (summary(AsyncTaskKind.MOVE_COMICS, status = AsyncTaskStatus.RUNNING, progress = halfway) to home) to "1 of 2",
            (summary(AsyncTaskKind.MOVE_COMICS, status = AsyncTaskStatus.PAUSED, progress = halfway) to home) to "Paused · 1 of 2",
        )

        for ((given, status) in statuses) {
            // When
            val line = TaskLine.of(given.first, given.second)

            // Then
            assertEquals(status, line.status)
        }
    }

    @Test
    fun testOnlyATaskThatLosesSomethingWarnsBeforeStopping() {
        // When
        val warning = AsyncTaskKind.entries.filter { TaskLine.of(summary(it), sync.state.value).stopWarning != null }

        // Then
        assertEquals(
            listOf(AsyncTaskKind.ADD_SCAN, AsyncTaskKind.LOOK_UP_COMIC, AsyncTaskKind.SYNC_PULL_LIST, AsyncTaskKind.SAVE_SHELF_LAYOUT),
            warning,
        )
    }
}
