package com.guturner.longbox.domain.tasking.entities

import com.guturner.longbox.domain.tasking.constants.AsyncTaskOutcome

/** A task that has ended (FEAT-52): [task] is how it last stood. */
data class FinishedAsyncTask(
    val task: AsyncTaskSummary,
    val outcome: AsyncTaskOutcome,
    val finishedAtEpochMillis: Long,
)
