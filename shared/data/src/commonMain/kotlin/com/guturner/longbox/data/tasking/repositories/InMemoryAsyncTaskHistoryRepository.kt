package com.guturner.longbox.data.tasking.repositories

import com.guturner.longbox.domain.tasking.constants.AsyncTaskOutcome
import com.guturner.longbox.domain.tasking.entities.AsyncTaskSummary
import com.guturner.longbox.domain.tasking.entities.FinishedAsyncTask
import com.guturner.longbox.domain.tasking.repositories.AsyncTaskHistoryRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** The last [MAX_KEPT] tasks to finish since the app was opened (FEAT-52). Nothing depends on them, so they aren't saved. */
class InMemoryAsyncTaskHistoryRepository(private val nowMillis: () -> Long) : AsyncTaskHistoryRepository {
    private val finished = MutableStateFlow(emptyList<FinishedAsyncTask>())

    override fun observeFinishedTasks(): Flow<List<FinishedAsyncTask>> = finished.asStateFlow()

    override fun recordFinishedTask(
        task: AsyncTaskSummary,
        outcome: AsyncTaskOutcome,
    ) {
        val latest = FinishedAsyncTask(task, outcome, nowMillis())
        finished.update { before -> (listOf(latest) + before.filterNot { it.task.id == task.id }).take(MAX_KEPT) }
    }

    override fun clearFinishedTasks() {
        finished.value = emptyList()
    }

    internal companion object {
        const val MAX_KEPT = 50
    }
}
