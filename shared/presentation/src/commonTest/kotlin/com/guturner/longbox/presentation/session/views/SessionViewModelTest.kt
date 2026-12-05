package com.guturner.longbox.presentation.session.views

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.session.repositories.SessionRepository
import com.guturner.longbox.presentation.common.UiMessage
import com.guturner.longbox.presentation.common.toUiMessage
import com.guturner.longbox.presentation.session.constants.SessionPhase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SessionViewModelTest {

    /**
     * Behaves like the token-backed session repository: restoring signs in when a saved session
     * exists, sign-in succeeds unless [signInError] is set, and every call is recorded. Set
     * [restoreGate] to hold the startup restore in flight.
     */
    private class RecordingSessionRepository : SessionRepository {
        override val isSignedIn = MutableStateFlow(false)
        var hasSavedSession = false
        var restoreGate: CompletableDeferred<Unit>? = null
        var signInError: ApplicationError? = null
        var restoreCount = 0
        var signOutCount = 0
        val signInIdTokens = mutableListOf<String>()

        override suspend fun restoreSession(): Boolean {
            restoreCount++
            restoreGate?.await()
            if (hasSavedSession) isSignedIn.value = true
            return hasSavedSession
        }
        override suspend fun signInWithGoogle(idToken: String): Result<Unit> {
            signInIdTokens += idToken
            signInError?.let { return Result.Failure(it) }
            isSignedIn.value = true
            return Result.Success(Unit)
        }
        override suspend fun signOut() {
            signOutCount++
            isSignedIn.value = false
        }
    }

    private val mainDispatcher = UnconfinedTestDispatcher()
    private val sessionRepository = RecordingSessionRepository()

    @BeforeTest
    fun setup() { Dispatchers.setMain(mainDispatcher) }

    @AfterTest
    fun tearDown() { Dispatchers.resetMain() }

    /** Built per test so each can set up the saved session before the startup restore runs. */
    private fun viewModel() = SessionViewModel(sessionRepository)

    @Test
    fun testRestoresSessionOnceOnStartup() {
        // Given / When
        viewModel()

        // Then
        assertEquals(1, sessionRepository.restoreCount)
    }

    @Test
    fun testShowsRestoringUntilRestoreFinishes() {
        // Given: the server is slow to confirm the saved session
        val gate = CompletableDeferred<Unit>()
        sessionRepository.restoreGate = gate
        sessionRepository.hasSavedSession = true

        // When
        val vm = viewModel()

        // Then: a splash, not the sign-in screen, while we find out
        assertEquals(SessionPhase.RESTORING, vm.phase.value)
        gate.complete(Unit)
        mainDispatcher.scheduler.runCurrent()
        assertEquals(SessionPhase.SIGNED_IN, vm.phase.value)
    }

    @Test
    fun testStaysRestoringEvenIfSignedInBeforeRestoreFinishes() {
        // Given: the repository already reports signed in from cache, but restore is still checking
        sessionRepository.isSignedIn.value = true
        sessionRepository.restoreGate = CompletableDeferred()

        // When
        val vm = viewModel()

        // Then
        assertEquals(SessionPhase.RESTORING, vm.phase.value,
            "The library must not open until restore confirms the session is still valid")
    }

    @Test
    fun testSavedSessionGoesStraightToSignedIn() {
        // Given
        sessionRepository.hasSavedSession = true

        // When
        val vm = viewModel()

        // Then
        assertEquals(SessionPhase.SIGNED_IN, vm.phase.value)
        assertNull(vm.message.value)
    }

    @Test
    fun testNoSavedSessionShowsSignedOut() {
        // Given / When: first launch
        val vm = viewModel()

        // Then
        assertEquals(SessionPhase.SIGNED_OUT, vm.phase.value)
        assertNull(vm.message.value, "First launch is not an error")
    }

    @Test
    fun testGoogleSignInSignsIn() {
        // Given
        val vm = viewModel()

        // When
        vm.onGoogleIdToken("google-id-token")

        // Then
        assertEquals(listOf("google-id-token"), sessionRepository.signInIdTokens)
        assertEquals(SessionPhase.SIGNED_IN, vm.phase.value)
        assertNull(vm.message.value)
    }

    @Test
    fun testCancelledSignInShowsMessageWithoutCallingServer() {
        // Given
        val vm = viewModel()

        // When: the user backed out of Google's account picker
        vm.onGoogleIdToken(null)

        // Then
        assertEquals(UiMessage("Sign-in was cancelled."), vm.message.value)
        assertTrue(sessionRepository.signInIdTokens.isEmpty())
        assertEquals(SessionPhase.SIGNED_OUT, vm.phase.value)
    }

    @Test
    fun testUnauthorizedAccountShowsNotAllowedMessage() {
        // Given: the server's allow-list doesn't include this Google account
        sessionRepository.signInError = ApplicationError.Unauthorized
        val vm = viewModel()

        // When
        vm.onGoogleIdToken("google-id-token")

        // Then: not the generic "session expired" text Unauthorized means elsewhere
        assertEquals(UiMessage("That Google account isn't allowed on this server."), vm.message.value)
        assertEquals(SessionPhase.SIGNED_OUT, vm.phase.value)
    }

    @Test
    fun testOtherSignInFailureShowsMappedMessage() {
        // Given: roaming without Tailscale
        sessionRepository.signInError = ApplicationError.Offline
        val vm = viewModel()

        // When
        vm.onGoogleIdToken("google-id-token")

        // Then
        assertEquals(ApplicationError.Offline.toUiMessage(), vm.message.value)
        assertEquals(SessionPhase.SIGNED_OUT, vm.phase.value)
    }

    @Test
    fun testSuccessfulSignInClearsPreviousError() {
        // Given: the first attempt failed while offline
        sessionRepository.signInError = ApplicationError.Offline
        val vm = viewModel()
        vm.onGoogleIdToken("google-id-token")

        // When: back on the home network, try again
        sessionRepository.signInError = null
        vm.onGoogleIdToken("google-id-token")

        // Then
        assertNull(vm.message.value, "A stale error must not linger on the signed-in screen")
        assertEquals(SessionPhase.SIGNED_IN, vm.phase.value)
    }

    @Test
    fun testSignOutReturnsToSignedOut() {
        // Given
        sessionRepository.hasSavedSession = true
        val vm = viewModel()

        // When
        vm.signOut()

        // Then
        assertEquals(1, sessionRepository.signOutCount)
        assertEquals(SessionPhase.SIGNED_OUT, vm.phase.value)
    }

    @Test
    fun testSessionEndedByRepositoryReturnsToSignedOut() {
        // Given: signed in
        sessionRepository.hasSavedSession = true
        val vm = viewModel()

        // When: the refresh token is rejected in the background and the repository signs out
        sessionRepository.isSignedIn.value = false

        // Then: the app drops back to sign-in without the user doing anything
        assertEquals(SessionPhase.SIGNED_OUT, vm.phase.value)
    }
}
