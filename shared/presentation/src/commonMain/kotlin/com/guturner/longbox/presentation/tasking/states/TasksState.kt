package com.guturner.longbox.presentation.tasking.states

import com.guturner.longbox.domain.common.AsyncTaskId
import com.guturner.longbox.domain.session.entities.SyncState
import com.guturner.longbox.domain.tasking.constants.AsyncTaskKind
import com.guturner.longbox.domain.tasking.constants.AsyncTaskOutcome
import com.guturner.longbox.domain.tasking.constants.AsyncTaskStatus
import com.guturner.longbox.domain.tasking.entities.AsyncTaskSummary
import com.guturner.longbox.domain.tasking.entities.FinishedAsyncTask
import com.guturner.longbox.presentation.common.UiMessage

/** The Tasks screen (FEAT-52): what's going on, and what ended lately. */
data class TasksState(
    val active: List<TaskLine> = emptyList(),
    val finished: List<FinishedTaskLine> = emptyList(),
    val message: UiMessage? = null,
)

/** A task still going. */
data class TaskLine(
    val id: AsyncTaskId,
    val title: String,
    val status: String,
    /** From 0 to 1; null when there's no telling. */
    val progress: Float?,
    val isPaused: Boolean,
    val canStop: Boolean,
    /** What stopping it loses, to ask about first; null when it loses nothing. */
    val stopWarning: String?,
) {
    companion object {
        fun of(
            task: AsyncTaskSummary,
            sync: SyncState,
        ) = TaskLine(
            id = task.id,
            title = titleOf(task),
            status = statusOf(task, sync),
            progress = task.progress?.takeIf { it.total > 0 }?.let { it.done.toFloat() / it.total },
            isPaused = task.status == AsyncTaskStatus.PAUSED,
            canStop = task.canStop,
            stopWarning = stopWarningOf(task.kind),
        )

        private fun statusOf(
            task: AsyncTaskSummary,
            sync: SyncState,
        ): String {
            val progress = task.progress?.let { "${it.done} of ${it.total}" }
            return when (task.status) {
                AsyncTaskStatus.PAUSED -> listOfNotNull("Paused", progress).joinToString(" · ")

                AsyncTaskStatus.RUNNING -> progress ?: "Running"

                AsyncTaskStatus.WAITING -> when {
                    // The server goes on with its lookups whether this device can reach it or not.
                    task.kind == AsyncTaskKind.LOOK_UP_COMIC -> "Waiting for the catalog"

                    sync.isPaused && task.kind in SENT_BY_LIBRARY_SYNC -> "Waiting for library sync, which is paused"

                    !sync.isServerReachable && !sync.isPaused -> "Waiting for the server"

                    else -> "Waiting"
                }
            }
        }

        private fun stopWarningOf(kind: AsyncTaskKind): String? = when (kind) {
            AsyncTaskKind.ADD_SCAN -> "This scan won't be added to your collection."

            AsyncTaskKind.LOOK_UP_COMIC -> "The scan stays in your collection as not in the catalog. You can link it to its comic by hand, or scan it again."

            AsyncTaskKind.SYNC_PULL_LIST -> "Pull list changes that haven't been sent yet will be lost."

            AsyncTaskKind.SAVE_SHELF_LAYOUT -> "Your shelves go back to how they were last saved."

            // The comic comes back, the library syncs again later, and comics not moved stay where they are.
            AsyncTaskKind.REMOVE_COMIC, AsyncTaskKind.SYNC_LIBRARY, AsyncTaskKind.MOVE_COMICS -> null
        }

        private val SENT_BY_LIBRARY_SYNC = setOf(AsyncTaskKind.ADD_SCAN, AsyncTaskKind.REMOVE_COMIC)
    }
}

/** A task that has ended. */
data class FinishedTaskLine(
    val id: AsyncTaskId,
    val title: String,
    val outcome: String,
    val hasFailed: Boolean,
    val finishedAtEpochMillis: Long,
) {
    companion object {
        fun of(finished: FinishedAsyncTask) = FinishedTaskLine(
            id = finished.task.id,
            title = titleOf(finished.task),
            outcome = when (finished.outcome) {
                AsyncTaskOutcome.DONE -> "Done"
                AsyncTaskOutcome.STOPPED -> "Stopped"
                AsyncTaskOutcome.FAILED -> if (finished.task.kind == AsyncTaskKind.LOOK_UP_COMIC) "Not in catalog" else "Failed"
            },
            hasFailed = finished.outcome == AsyncTaskOutcome.FAILED,
            finishedAtEpochMillis = finished.finishedAtEpochMillis,
        )
    }
}

private fun titleOf(task: AsyncTaskSummary): String = when (task.kind) {
    AsyncTaskKind.ADD_SCAN -> "Add scan ${task.subject.orEmpty()}".trim()

    AsyncTaskKind.REMOVE_COMIC -> "Remove ${task.subject ?: "a comic"}"

    AsyncTaskKind.LOOK_UP_COMIC -> "Look up ${task.subject ?: "a comic"}"

    AsyncTaskKind.SYNC_LIBRARY -> "Sync library"

    AsyncTaskKind.SYNC_PULL_LIST -> listOfNotNull("Sync pull list", task.subject).joinToString(" · ")

    AsyncTaskKind.SAVE_SHELF_LAYOUT -> "Save shelf layout"

    AsyncTaskKind.MOVE_COMICS -> {
        val count = task.progress?.total ?: 1
        "Move ${if (count == 1) "1 comic" else "$count comics"} to ${task.subject ?: "a container"}"
    }
}
