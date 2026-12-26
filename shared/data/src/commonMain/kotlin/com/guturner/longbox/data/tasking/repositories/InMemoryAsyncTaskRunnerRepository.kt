package com.guturner.longbox.data.tasking.repositories

import com.guturner.longbox.data.tasking.entities.ActionAsyncTask
import com.guturner.longbox.domain.common.AsyncTaskId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.tasking.constants.AsyncTaskKind
import com.guturner.longbox.domain.tasking.constants.AsyncTaskOutcome
import com.guturner.longbox.domain.tasking.constants.AsyncTaskStatus
import com.guturner.longbox.domain.tasking.entities.AsyncTask
import com.guturner.longbox.domain.tasking.entities.AsyncTaskProgress
import com.guturner.longbox.domain.tasking.entities.AsyncTaskSummary
import com.guturner.longbox.domain.tasking.repositories.AsyncTaskHistoryRepository
import com.guturner.longbox.domain.tasking.repositories.AsyncTaskRepository
import com.guturner.longbox.domain.tasking.repositories.AsyncTaskRunnerRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Runs tasks made of steps for as long as the app is open (FEAT-52). */
class InMemoryAsyncTaskRunnerRepository(
    private val history: AsyncTaskHistoryRepository,
    private val nowMillis: () -> Long,
) : AsyncTaskRunnerRepository,
    AsyncTaskRepository {

    private data class Job(
        val summary: AsyncTaskSummary,
        val isStopped: Boolean = false,
    )

    private val jobs = MutableStateFlow(emptyMap<AsyncTaskId, Job>())

    override fun observeTasks(): Flow<List<AsyncTask>> = jobs.map { running -> running.values.filterNot { it.isStopped }.map { asAsyncTask(it.summary) } }

    @OptIn(ExperimentalUuidApi::class)
    override suspend fun <T, R> runEach(
        kind: AsyncTaskKind,
        subject: String?,
        items: Collection<T>,
        step: suspend (T) -> Result<R>,
    ): Map<T, Result<R>> {
        val id = AsyncTaskId("job-${Uuid.random()}")
        val results = MutableStateFlow(emptyMap<T, Result<R>>())
        jobs.update {
            it + (id to Job(AsyncTaskSummary(id, kind, subject, AsyncTaskStatus.RUNNING, AsyncTaskProgress(0, items.size), nowMillis())))
        }
        try {
            coroutineScope {
                val turns = Semaphore(STEPS_AT_ONCE)
                items.forEach { item ->
                    launch {
                        turns.withPermit {
                            if (!isStillWanted(id)) return@withPermit
                            val result = step(item)
                            results.update { it + (item to result) }
                            change(id) { it.copy(progress = AsyncTaskProgress(results.value.size, items.size)) }
                        }
                    }
                }
            }
            finish(id, isAllTried = results.value.size == items.size, hasFailed = results.value.values.any { it is Result.Failure })
        } catch (e: CancellationException) {
            finish(id, isAllTried = false, hasFailed = false)
            throw e
        } finally {
            jobs.update { it - id }
        }
        return results.value
    }

    /** Waits while the task is paused; false once it's stopped. */
    private suspend fun isStillWanted(id: AsyncTaskId): Boolean {
        val job = jobs.map { it[id] }.first { it == null || it.isStopped || it.summary.status != AsyncTaskStatus.PAUSED }
        return job != null && !job.isStopped
    }

    private fun finish(
        id: AsyncTaskId,
        isAllTried: Boolean,
        hasFailed: Boolean,
    ) {
        val outcome = when {
            !isAllTried -> AsyncTaskOutcome.STOPPED
            hasFailed -> AsyncTaskOutcome.FAILED
            else -> AsyncTaskOutcome.DONE
        }
        jobs.value[id]?.let { history.recordFinishedTask(it.summary, outcome) }
    }

    private fun change(
        id: AsyncTaskId,
        change: (AsyncTaskSummary) -> AsyncTaskSummary,
    ): Result<Unit> {
        jobs.update { running -> running[id]?.let { running + (id to it.copy(summary = change(it.summary))) } ?: running }
        return Result.Success(Unit)
    }

    private fun asAsyncTask(summary: AsyncTaskSummary) = ActionAsyncTask(
        summary,
        onPause = { change(summary.id) { it.copy(status = AsyncTaskStatus.PAUSED) } },
        onResume = { change(summary.id) { it.copy(status = AsyncTaskStatus.RUNNING) } },
        onStop = {
            jobs.update { running -> running[summary.id]?.let { running + (summary.id to it.copy(isStopped = true)) } ?: running }
            Result.Success(Unit)
        },
    )

    private companion object {
        const val STEPS_AT_ONCE = 4
    }
}
