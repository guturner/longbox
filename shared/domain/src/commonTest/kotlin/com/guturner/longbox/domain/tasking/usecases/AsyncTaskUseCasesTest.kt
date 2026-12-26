package com.guturner.longbox.domain.tasking.usecases

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.AsyncTaskId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.tasking.constants.AsyncTaskKind
import com.guturner.longbox.domain.tasking.constants.AsyncTaskOutcome
import com.guturner.longbox.domain.tasking.entities.AsyncTask
import com.guturner.longbox.domain.tasking.entities.AsyncTaskSummary
import com.guturner.longbox.domain.tasking.entities.FinishedAsyncTask
import com.guturner.longbox.domain.tasking.repositories.AsyncTaskHistoryRepository
import com.guturner.longbox.domain.tasking.repositories.AsyncTaskRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** FEAT-52: the Tasks screen's buttons. */
class AsyncTaskUseCasesTest {

    private val asked = mutableListOf<String>()
    private var answer: Result<Unit> = Result.Success(Unit)

    private inner class FakeTask(id: String) : AsyncTask {
        override val summary = AsyncTaskSummary(AsyncTaskId(id), AsyncTaskKind.ADD_SCAN)

        override suspend fun pause() = answer("pause")

        override suspend fun resume() = answer("resume")

        override suspend fun stop() = answer("stop")

        private fun answer(action: String): Result<Unit> {
            asked += "$action ${summary.id.value}"
            return answer
        }
    }

    private val tasks = object : AsyncTaskRepository {
        override fun observeTasks(): Flow<List<AsyncTask>> = flowOf(listOf(FakeTask("a"), FakeTask("b")))
    }

    @Test
    fun testEachControlsOnlyTheTaskAskedAbout() = runTest {
        // When
        PauseAsyncTaskUseCase(tasks)(AsyncTaskId("b"))
        ResumeAsyncTaskUseCase(tasks)(AsyncTaskId("b"))
        StopAsyncTaskUseCase(tasks)(AsyncTaskId("a"))

        // Then
        assertEquals(listOf("pause b", "resume b", "stop a"), asked)
    }

    @Test
    fun testATaskThatFinishedMeanwhileNeedsNothingDone() = runTest {
        // When
        val results = listOf(
            PauseAsyncTaskUseCase(tasks)(AsyncTaskId("gone")),
            ResumeAsyncTaskUseCase(tasks)(AsyncTaskId("gone")),
            StopAsyncTaskUseCase(tasks)(AsyncTaskId("gone")),
        )

        // Then
        assertEquals(List(3) { Result.Success(Unit) }, results)
        assertEquals(emptyList(), asked)
    }

    @Test
    fun testAFailureIsPassedOn() = runTest {
        // Given
        answer = Result.Failure(ApplicationError.Offline)

        // When
        val result = StopAsyncTaskUseCase(tasks)(AsyncTaskId("a"))

        // Then
        assertEquals(answer, result)
    }

    @Test
    fun testClearingEmptiesTheHistory() {
        // Given
        var cleared = 0
        val history = object : AsyncTaskHistoryRepository {
            override fun observeFinishedTasks(): Flow<List<FinishedAsyncTask>> = flowOf(emptyList())

            override fun recordFinishedTask(
                task: AsyncTaskSummary,
                outcome: AsyncTaskOutcome,
            ) = Unit

            override fun clearFinishedTasks() {
                cleared++
            }
        }

        // When
        ClearFinishedAsyncTasksUseCase(history)()

        // Then
        assertEquals(1, cleared)
    }
}
