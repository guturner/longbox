package com.guturner.longbox.presentation.tasking.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.common.AsyncTaskId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.session.repositories.SyncRepository
import com.guturner.longbox.domain.tasking.repositories.AsyncTaskHistoryRepository
import com.guturner.longbox.domain.tasking.repositories.AsyncTaskRepository
import com.guturner.longbox.domain.tasking.usecases.ClearFinishedAsyncTasksUseCase
import com.guturner.longbox.domain.tasking.usecases.PauseAsyncTaskUseCase
import com.guturner.longbox.domain.tasking.usecases.ResumeAsyncTaskUseCase
import com.guturner.longbox.domain.tasking.usecases.StopAsyncTaskUseCase
import com.guturner.longbox.presentation.common.UiMessage
import com.guturner.longbox.presentation.common.toUiMessage
import com.guturner.longbox.presentation.tasking.states.FinishedTaskLine
import com.guturner.longbox.presentation.tasking.states.TaskLine
import com.guturner.longbox.presentation.tasking.states.TasksState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The Tasks screen (FEAT-52): everything working in the background, to pause, resume or stop. */
class TasksViewModel(
    asyncTaskRepository: AsyncTaskRepository,
    asyncTaskHistoryRepository: AsyncTaskHistoryRepository,
    syncRepository: SyncRepository,
    private val pauseAsyncTaskUseCase: PauseAsyncTaskUseCase = PauseAsyncTaskUseCase(asyncTaskRepository),
    private val resumeAsyncTaskUseCase: ResumeAsyncTaskUseCase = ResumeAsyncTaskUseCase(asyncTaskRepository),
    private val stopAsyncTaskUseCase: StopAsyncTaskUseCase = StopAsyncTaskUseCase(asyncTaskRepository),
    private val clearFinishedAsyncTasksUseCase: ClearFinishedAsyncTasksUseCase = ClearFinishedAsyncTasksUseCase(asyncTaskHistoryRepository),
) : ViewModel() {
    private val message = MutableStateFlow<UiMessage?>(null)

    val state: StateFlow<TasksState> = combine(
        asyncTaskRepository.observeTasks(),
        asyncTaskHistoryRepository.observeFinishedTasks(),
        syncRepository.state,
        message,
    ) { tasks, finished, sync, message ->
        TasksState(tasks.map { TaskLine.of(it.summary, sync) }, finished.map(FinishedTaskLine::of), message)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TasksState())

    fun pause(id: AsyncTaskId) = control { pauseAsyncTaskUseCase(id) }

    fun resume(id: AsyncTaskId) = control { resumeAsyncTaskUseCase(id) }

    fun stop(id: AsyncTaskId) = control { stopAsyncTaskUseCase(id) }

    fun clearFinished() = clearFinishedAsyncTasksUseCase()

    fun dismissMessage() {
        message.value = null
    }

    private fun control(action: suspend () -> Result<Unit>) {
        viewModelScope.launch {
            val result = action()
            if (result is Result.Failure) message.value = result.error.toUiMessage()
        }
    }
}
