package com.guturner.longbox.domain.tasking.repositories

import com.guturner.longbox.domain.tasking.constants.AsyncTaskOutcome
import com.guturner.longbox.domain.tasking.entities.AsyncTaskSummary
import com.guturner.longbox.domain.tasking.entities.FinishedAsyncTask
import kotlinx.coroutines.flow.Flow

/** The tasks that ended lately, newest first (FEAT-52), so one too quick to see running still leaves its line. */
interface AsyncTaskHistoryRepository {
    fun observeFinishedTasks(): Flow<List<FinishedAsyncTask>>

    /** Replaces the last finish of the same task, so one that runs over and over keeps to one line. */
    fun recordFinishedTask(
        task: AsyncTaskSummary,
        outcome: AsyncTaskOutcome,
    )

    fun clearFinishedTasks()
}
