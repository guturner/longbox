package com.guturner.longbox.domain.tasking.repositories

import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.tasking.constants.AsyncTaskKind

/** Runs work made of many steps as one task (FEAT-52), which can be paused and stopped between them. */
interface AsyncTaskRunnerRepository {
    /**
     * Runs [step] for each of [items], a few at a time, and returns once all have run or the task is stopped. An item
     * whose step never ran, because the task was stopped first, isn't in the answer.
     */
    suspend fun <T, R> runEach(
        kind: AsyncTaskKind,
        subject: String?,
        items: Collection<T>,
        step: suspend (T) -> Result<R>,
    ): Map<T, Result<R>>
}
