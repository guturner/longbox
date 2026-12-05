package com.guturner.longbox.domain.session.repositories

import com.guturner.longbox.domain.common.Result
import kotlinx.coroutines.flow.StateFlow

/** Client-side session with the Longbox server. */
interface SessionRepository {
    val isSignedIn: StateFlow<Boolean>
    suspend fun restoreSession(): Boolean
    suspend fun signInWithGoogle(idToken: String): Result<Unit>
    suspend fun signOut()
}
