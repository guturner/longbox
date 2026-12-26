package com.guturner.longbox.domain.tasking.usecases

import com.guturner.longbox.domain.common.AsyncTaskId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.tasking.repositories.AsyncTaskRepository
import kotlinx.coroutines.flow.first

/** Lets a paused task go on (FEAT-52). One that finished meanwhile needs nothing done, so that's no failure. */
class ResumeAsyncTaskUseCase(private val asyncTaskRepository: AsyncTaskRepository) {
    suspend operator fun invoke(id: AsyncTaskId): Result<Unit> =
        asyncTaskRepository.observeTasks().first().firstOrNull { it.summary.id == id }?.resume() ?: Result.Success(Unit)
}
