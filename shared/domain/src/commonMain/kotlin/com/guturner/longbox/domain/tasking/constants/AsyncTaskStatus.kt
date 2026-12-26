package com.guturner.longbox.domain.tasking.constants

/** Where a task that isn't finished stands (FEAT-52). */
enum class AsyncTaskStatus {
    /** Its turn hasn't come: something is ahead of it, or the server can't be reached. */
    WAITING,
    RUNNING,

    /** Held until it's resumed. */
    PAUSED,
}
