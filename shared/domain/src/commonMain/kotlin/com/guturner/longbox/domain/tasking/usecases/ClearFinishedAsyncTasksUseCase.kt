package com.guturner.longbox.domain.tasking.usecases

import com.guturner.longbox.domain.tasking.repositories.AsyncTaskHistoryRepository

/** Empties the list of finished tasks (FEAT-52). */
class ClearFinishedAsyncTasksUseCase(private val asyncTaskHistoryRepository: AsyncTaskHistoryRepository) {
    operator fun invoke() = asyncTaskHistoryRepository.clearFinishedTasks()
}
