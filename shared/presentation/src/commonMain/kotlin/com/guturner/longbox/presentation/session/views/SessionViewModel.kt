package com.guturner.longbox.presentation.session.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.session.repositories.SessionRepository
import com.guturner.longbox.domain.session.usecases.FinishSignInUseCase
import com.guturner.longbox.domain.session.usecases.RestoreSessionUseCase
import com.guturner.longbox.domain.session.usecases.SignOutUseCase
import com.guturner.longbox.domain.session.usecases.StartSignInUseCase
import com.guturner.longbox.presentation.common.UiMessage
import com.guturner.longbox.presentation.common.toUiMessage
import com.guturner.longbox.presentation.session.constants.SessionPhase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SessionViewModel(
    sessionRepository: SessionRepository,
    private val restoreSessionUseCase: RestoreSessionUseCase = RestoreSessionUseCase(sessionRepository),
    private val startSignInUseCase: StartSignInUseCase = StartSignInUseCase(sessionRepository),
    private val finishSignInUseCase: FinishSignInUseCase = FinishSignInUseCase(sessionRepository),
    private val signOutUseCase: SignOutUseCase = SignOutUseCase(sessionRepository),
) : ViewModel() {

    private val restoring = MutableStateFlow(true)
    private val messageState = MutableStateFlow<UiMessage?>(null)
    val message: StateFlow<UiMessage?> = messageState.asStateFlow()

    val phase: StateFlow<SessionPhase> = combine(restoring, sessionRepository.isSignedIn) { r, signedIn ->
        when {
            r -> SessionPhase.RESTORING
            signedIn -> SessionPhase.SIGNED_IN
            else -> SessionPhase.SIGNED_OUT
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SessionPhase.RESTORING)

    private val restore = viewModelScope.launch {
        restoreSessionUseCase()
        restoring.value = false
    }

    /**
     * The page to open in a browser to sign in, which sends the browser back to [returnTo] (FIX-103). Null when there's
     * none to be had, and [message] says why.
     */
    suspend fun signInPage(returnTo: String): String? = when (val page = startSignInUseCase(returnTo)) {
        is Result.Success -> page.value.also { messageState.value = null }
        is Result.Failure -> null.also { messageState.value = page.error.toUiMessage() }
    }

    /** The browser came back from signing in, to [address]. */
    fun onSignInReturned(address: String) {
        viewModelScope.launch {
            // On the web and Android the app may have only just started, and a restore that finds nothing signs it out.
            restore.join()
            val result = finishSignInUseCase(address)
            messageState.value = (result as? Result.Failure)?.let {
                if (it.error is ApplicationError.Unauthorized) {
                    UiMessage("That Google account isn't allowed on this server.")
                } else {
                    it.error.toUiMessage()
                }
            }
        }
    }

    fun signOut() {
        viewModelScope.launch { signOutUseCase() }
    }
}
