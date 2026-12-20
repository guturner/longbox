package com.guturner.longbox.domain.session.usecases

import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.session.repositories.SessionRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SessionUseCasesTest {

    private val calls = mutableListOf<String>()
    private val sessions = object : SessionRepository {
        override val isSignedIn: StateFlow<Boolean> = MutableStateFlow(false)

        override suspend fun restoreSession(): Boolean {
            calls += "restore"
            return true
        }

        override suspend fun signInWithGoogle(idToken: String): Result<Unit> {
            calls += "sign in $idToken"
            return Result.Success(Unit)
        }

        override suspend fun signOut() {
            calls += "sign out"
        }
    }

    @Test
    fun testTheSessionIsRestoredSignedInAndOut() = runTest {
        // When
        val restored = RestoreSessionUseCase(sessions)()
        SignInWithGoogleUseCase(sessions)("token")
        SignOutUseCase(sessions)()

        // Then
        assertTrue(restored)
        assertEquals(listOf("restore", "sign in token", "sign out"), calls)
    }
}
