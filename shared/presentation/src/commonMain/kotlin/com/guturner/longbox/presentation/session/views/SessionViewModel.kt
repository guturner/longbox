package com.guturner.longbox.presentation.session.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.session.repositories.SessionRepository
import com.guturner.longbox.domain.session.usecases.RestoreSessionUseCase
import com.guturner.longbox.domain.session.usecases.SignInWithGoogleUseCase
import com.guturner.longbox.domain.session.usecases.SignOutUseCase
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
    private val signInWithGoogleUseCase: SignInWithGoogleUseCase = SignInWithGoogleUseCase(sessionRepository),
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

    init {
        viewModelScope.launch {
            restoreSessionUseCase()
            restoring.value = false
        }
    }

    /** [idToken] comes from the platform's Google sign-in (Credential Manager, browser, GIS). */
    fun onGoogleIdToken(idToken: String?) {
        if (idToken == null) {
            messageState.value = UiMessage("Sign-in was cancelled.")
            return
        }
        viewModelScope.launch {
            val result = signInWithGoogleUseCase(idToken)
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
