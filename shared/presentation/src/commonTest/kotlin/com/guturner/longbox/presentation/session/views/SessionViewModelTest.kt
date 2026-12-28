package com.guturner.longbox.presentation.session.views

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.presentation.FakeSessionRepository
import com.guturner.longbox.presentation.common.UiMessage
import com.guturner.longbox.presentation.common.toUiMessage
import com.guturner.longbox.presentation.session.constants.SessionPhase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class SessionViewModelTest {

    private val mainDispatcher = UnconfinedTestDispatcher()
    private val sessionRepository = FakeSessionRepository()

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(mainDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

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
        assertEquals(
            SessionPhase.RESTORING,
            vm.phase.value,
            "The library must not open until restore confirms the session is still valid",
        )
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
        vm.onSignInReturned("longbox://signed-in?code=c")

        // Then
        assertEquals("longbox://signed-in?code=c", sessionRepository.signedInWith)
        assertEquals(SessionPhase.SIGNED_IN, vm.phase.value)
        assertNull(vm.message.value)
    }

    @Test
    fun testWithNoPageToSignInOnItSaysWhy() = runTest {
        // Given
        sessionRepository.signInPageError = ApplicationError.InvalidInput("This server isn't set up.")
        val vm = viewModel()

        // When / Then
        assertNull(vm.signInPage("web"))
        assertEquals(UiMessage("This server isn't set up."), vm.message.value)

        // When / Then: once it is, the message goes
        sessionRepository.signInPageError = null
        assertEquals("https://longbox.test/sign-in?return_to=web", vm.signInPage("web"))
        assertNull(vm.message.value)
    }

    @Test
    fun testTheAnswerThatStartedTheAppWaitsForTheRestoreItWouldLoseTo() {
        // Given: the web app, opened by the browser coming back, and still finding out it has no session
        val gate = CompletableDeferred<Unit>()
        sessionRepository.restoreGate = gate
        val vm = viewModel()

        // When
        vm.onSignInReturned("?code=c&state=s")
        gate.complete(Unit)
        mainDispatcher.scheduler.runCurrent()

        // Then
        assertEquals(SessionPhase.SIGNED_IN, vm.phase.value)
    }

    @Test
    fun testUnauthorizedAccountShowsNotAllowedMessage() {
        // Given: the server's allow-list doesn't include this Google account
        sessionRepository.signInError = ApplicationError.Unauthorized
        val vm = viewModel()

        // When
        vm.onSignInReturned("longbox://signed-in?code=c")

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
        vm.onSignInReturned("longbox://signed-in?code=c")

        // Then
        assertEquals(ApplicationError.Offline.toUiMessage(), vm.message.value)
        assertEquals(SessionPhase.SIGNED_OUT, vm.phase.value)
    }

    @Test
    fun testSuccessfulSignInClearsPreviousError() {
        // Given: the first attempt failed while offline
        sessionRepository.signInError = ApplicationError.Offline
        val vm = viewModel()
        vm.onSignInReturned("longbox://signed-in?code=c")

        // When: back on the home network, try again
        sessionRepository.signInError = null
        vm.onSignInReturned("longbox://signed-in?code=c")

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
        assertFalse(sessionRepository.isSignedIn.value)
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
