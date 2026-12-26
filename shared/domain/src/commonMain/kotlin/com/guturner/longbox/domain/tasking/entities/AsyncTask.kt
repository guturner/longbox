package com.guturner.longbox.domain.tasking.entities

import com.guturner.longbox.domain.common.Result

/**
 * Work that goes on in the background (FEAT-52). Anything the apps do asynchronously that changes the account's data,
 * or keeps this device in step with it, is one of these, so it shows on the Tasks screen and can be held or called off.
 *
 * Pausing never interrupts a request already sent: it takes effect before the next one.
 */
interface AsyncTask {
    val summary: AsyncTaskSummary

    /** Holds the task until [resume], keeping what it has done and what's left. */
    suspend fun pause(): Result<Unit>

    suspend fun resume(): Result<Unit>

    /** Ends the task for good. What's done stays done; what's left won't be. */
    suspend fun stop(): Result<Unit>
}
