package com.guturner.longbox.domain.tasking.usecases

import com.guturner.longbox.domain.common.AsyncTaskId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.tasking.repositories.AsyncTaskRepository
import kotlinx.coroutines.flow.first

/** Ends a task for good (FEAT-52); what it has done stays done. One that finished meanwhile needs nothing done, so that's no failure. */
class StopAsyncTaskUseCase(private val asyncTaskRepository: AsyncTaskRepository) {
    suspend operator fun invoke(id: AsyncTaskId): Result<Unit> =
        asyncTaskRepository.observeTasks().first().firstOrNull { it.summary.id == id }?.stop() ?: Result.Success(Unit)
}
