package com.guturner.longbox.domain.tasking.constants

/** How a finished task ended (FEAT-52). */
enum class AsyncTaskOutcome {
    DONE,

    /** The user stopped it. */
    STOPPED,
    FAILED,
}
