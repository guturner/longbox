package com.guturner.longbox.data.tasking.entities

import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.tasking.entities.AsyncTask
import com.guturner.longbox.domain.tasking.entities.AsyncTaskSummary

/** An [AsyncTask] whose controls are the repository's that runs it (FEAT-52). */
internal class ActionAsyncTask(
    override val summary: AsyncTaskSummary,
    private val onPause: suspend () -> Result<Unit>,
    private val onResume: suspend () -> Result<Unit>,
    private val onStop: suspend () -> Result<Unit>,
) : AsyncTask {
    override suspend fun pause(): Result<Unit> = onPause()

    override suspend fun resume(): Result<Unit> = onResume()

    override suspend fun stop(): Result<Unit> = onStop()
}
