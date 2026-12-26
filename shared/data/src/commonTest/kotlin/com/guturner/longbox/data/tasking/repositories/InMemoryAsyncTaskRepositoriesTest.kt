package com.guturner.longbox.data.tasking.repositories

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.AsyncTaskId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.tasking.constants.AsyncTaskKind
import com.guturner.longbox.domain.tasking.constants.AsyncTaskOutcome
import com.guturner.longbox.domain.tasking.constants.AsyncTaskStatus
import com.guturner.longbox.domain.tasking.entities.AsyncTask
import com.guturner.longbox.domain.tasking.entities.AsyncTaskProgress
import com.guturner.longbox.domain.tasking.entities.AsyncTaskSummary
import com.guturner.longbox.domain.tasking.repositories.AsyncTaskRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** FEAT-52: running a task in steps, keeping the finished ones, and showing every source's together. */
@OptIn(ExperimentalCoroutinesApi::class)
class InMemoryAsyncTaskRepositoriesTest {

    private var now = 0L
    private val history = InMemoryAsyncTaskHistoryRepository { now }
    private val runner = InMemoryAsyncTaskRunnerRepository(history) { now }

    /** Steps started, and what lets each finish. */
    private val started = mutableListOf<Int>()
    private val gates = List(6) { CompletableDeferred<Result<Unit>>() }

    private fun TestScope.moveSix() = async {
        runner.runEach(AsyncTaskKind.MOVE_COMICS, "Long Box 1", gates.indices.toList()) {
            started += it
            gates[it].await()
        }
    }

    private suspend fun task(): AsyncTask = runner.observeTasks().first().single()

    private suspend fun outcomes() = history.observeFinishedTasks().first().map { it.outcome }

    @Test
    fun testStepsRunAFewAtATimeAndCountUp() = runTest {
        // When
        val moving = moveSix()
        runCurrent()

        // Then
        assertEquals(listOf(0, 1, 2, 3), started)

        // When
        gates[0].complete(Result.Success(Unit))
        runCurrent()

        // Then
        assertEquals(listOf(0, 1, 2, 3, 4), started)
        assertEquals(AsyncTaskProgress(1, 6), task().summary.progress)
        assertEquals(AsyncTaskStatus.RUNNING, task().summary.status)

        // When
        gates.forEach { it.complete(Result.Success(Unit)) }

        // Then
        assertEquals(6, moving.await().size)
        assertEquals(emptyList(), runner.observeTasks().first())
        assertEquals(listOf(AsyncTaskOutcome.DONE), outcomes())
    }

    @Test
    fun testPausedItFinishesTheStepsUnderWayAndStartsNoMoreUntilResumed() = runTest {
        // Given
        val moving = moveSix()
        runCurrent()

        // When
        task().pause()
        gates.forEach { it.complete(Result.Success(Unit)) }
        runCurrent()

        // Then
        assertEquals(listOf(0, 1, 2, 3), started)
        assertEquals(AsyncTaskStatus.PAUSED, task().summary.status)
        assertEquals(AsyncTaskProgress(4, 6), task().summary.progress)

        // When
        task().resume()

        // Then
        assertEquals(6, moving.await().size)
    }

    @Test
    fun testStoppedWhilePausedItAnswersOnlyWhatRan() = runTest {
        // Given
        val moving = moveSix()
        runCurrent()
        task().pause()

        // When
        task().stop()
        gates.forEach { it.complete(Result.Success(Unit)) }

        // Then
        assertEquals(setOf(0, 1, 2, 3), moving.await().keys)
        assertEquals(listOf(AsyncTaskOutcome.STOPPED), outcomes())
    }

    @Test
    fun testAFailedStepFailsTheTaskWithoutHoldingUpTheRest() = runTest {
        // Given
        val moving = moveSix()
        gates.forEachIndexed { index, gate -> gate.complete(if (index == 2) Result.Failure(ApplicationError.Offline) else Result.Success(Unit)) }

        // When
        val results = moving.await()

        // Then
        assertEquals(6, results.size)
        assertEquals(listOf(AsyncTaskOutcome.FAILED), outcomes())
    }

    @Test
    fun testCanceledWithItsScreenItCountsAsStopped() = runTest {
        // Given
        val moving = launch { runner.runEach<Int, Unit>(AsyncTaskKind.MOVE_COMICS, null, listOf(1)) { awaitCancellation() } }
        runCurrent()

        // When
        moving.cancel()
        runCurrent()

        // Then
        assertEquals(emptyList(), runner.observeTasks().first())
        assertEquals(listOf(AsyncTaskOutcome.STOPPED), outcomes())
    }

    @Test
    fun testTheHistoryKeepsTheLatestOfEachTaskNewestFirstUpToItsLimit() = runTest {
        // Given
        val limit = InMemoryAsyncTaskHistoryRepository.MAX_KEPT

        // When
        for (id in 0..limit) {
            now = id.toLong()
            history.recordFinishedTask(summary("t$id"), AsyncTaskOutcome.DONE)
        }
        now = 1_000
        history.recordFinishedTask(summary("t5"), AsyncTaskOutcome.FAILED)

        // Then
        val kept = history.observeFinishedTasks().first()
        assertEquals(limit, kept.size)
        assertEquals(listOf("t5", "t$limit"), kept.take(2).map { it.task.id.value })
        assertEquals(1_000, kept.first().finishedAtEpochMillis)
        assertEquals(1, kept.count { it.task.id.value == "t5" })

        // When
        history.clearFinishedTasks()

        // Then
        assertEquals(emptyList(), history.observeFinishedTasks().first())
    }

    @Test
    fun testOneSourceStillLoadingDoesNotHoldUpTheRest() = runTest {
        // Given
        val loading = object : AsyncTaskRepository {
            override fun observeTasks(): Flow<List<AsyncTask>> = flow { awaitCancellation() }
        }
        val quiet = object : AsyncTaskRepository {
            override fun observeTasks(): Flow<List<AsyncTask>> = emptyFlow()
        }
        val moving = moveSix()
        runCurrent()

        // When
        val shown = CombinedAsyncTaskRepository(listOf(loading, runner, quiet)).observeTasks().first { it.isNotEmpty() }

        // Then
        assertEquals(listOf(AsyncTaskKind.MOVE_COMICS), shown.map { it.summary.kind })
        moving.cancel()
    }

    private fun summary(id: String) = AsyncTaskSummary(AsyncTaskId(id), AsyncTaskKind.ADD_SCAN)
}
