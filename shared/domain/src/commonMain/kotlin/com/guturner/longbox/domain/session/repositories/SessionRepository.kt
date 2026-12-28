package com.guturner.longbox.domain.session.repositories

import com.guturner.longbox.domain.common.Result
import kotlinx.coroutines.flow.StateFlow

/** Client-side session with the Longbox server. */
interface SessionRepository {
    val isSignedIn: StateFlow<Boolean>
    suspend fun restoreSession(): Boolean

    /** The page to open in a browser to sign in, which sends the browser back to [returnTo] afterwards (FIX-103). */
    suspend fun startSignIn(returnTo: String): Result<String>

    /** Signs in with what the browser brought back: [returnedTo] is the whole address it was sent to. */
    suspend fun finishSignIn(returnedTo: String): Result<Unit>
    suspend fun signOut()
}
