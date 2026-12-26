package com.guturner.longbox.domain.tasking.entities

import com.guturner.longbox.domain.common.AsyncTaskId
import com.guturner.longbox.domain.tasking.constants.AsyncTaskKind
import com.guturner.longbox.domain.tasking.constants.AsyncTaskStatus

/** An [AsyncTask] as it stands: what it works on, and what can be done to it now (FEAT-52). */
data class AsyncTaskSummary(
    val id: AsyncTaskId,
    val kind: AsyncTaskKind,
    /** What it works on, such as a barcode or a container's name; null when its [kind] says it all. */
    val subject: String? = null,
    val status: AsyncTaskStatus = AsyncTaskStatus.WAITING,
    /** How far along it is; null when it's done in one step. */
    val progress: AsyncTaskProgress? = null,
    val startedAtEpochMillis: Long? = null,
    /** False once stopping would come too late, as for a scan the server already has. */
    val canStop: Boolean = true,
)

/** [done] of [total] steps. */
data class AsyncTaskProgress(
    val done: Int,
    val total: Int,
)
