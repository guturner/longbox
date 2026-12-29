package com.guturner.longbox.presentation.session.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.session.entities.ServerAddress
import com.guturner.longbox.domain.session.results.ServerConnectionResult
import com.guturner.longbox.domain.session.usecases.ConnectToServerUseCase
import com.guturner.longbox.presentation.common.UiMessage
import com.guturner.longbox.presentation.common.toUiMessage
import com.guturner.longbox.presentation.session.states.ServerConnectionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Choosing the server this device uses, on first launch or from Settings (FIX-103). */
class ServerConnectionViewModel(
    private val connectToServerUseCase: ConnectToServerUseCase,
    currentAddress: String = "",
) : ViewModel() {
    private val mutableState = MutableStateFlow(ServerConnectionState(address = currentAddress))
    val state: StateFlow<ServerConnectionState> = mutableState.asStateFlow()

    /** The machine the address typed so far leads to, or null while it isn't an address. */
    val host: String? get() = (ServerAddress.parse(state.value.address) as? Result.Success)?.value?.host

    fun setAddress(address: String) = mutableState.update { it.copy(address = address, message = null, asksToStartOver = false) }

    fun connect() = connect(startOver = false)

    /** The user has agreed to lose what's on the device. */
    fun startOver() = connect(startOver = true)

    fun keepCurrentServer() = mutableState.update { it.copy(asksToStartOver = false) }

    private fun connect(startOver: Boolean) {
        if (state.value.isConnecting) return
        mutableState.update { it.copy(isConnecting = true, message = null, asksToStartOver = false) }
        viewModelScope.launch {
            val result = connectToServerUseCase(state.value.address, startOver)
            mutableState.update {
                when (result) {
                    ServerConnectionResult.Connected -> it.copy(isConnecting = false, isDone = true)
                    ServerConnectionResult.DifferentServer -> it.copy(isConnecting = false, asksToStartOver = true)
                    is ServerConnectionResult.Failed -> it.copy(isConnecting = false, message = messageFor(result.error))
                }
            }
        }
    }

    private fun messageFor(error: ApplicationError): UiMessage = when (error) {
        ApplicationError.Offline -> UiMessage("Nothing answered at that address. Check it, and that this device is on your home network or Tailscale.")
        else -> error.toUiMessage()
    }
}
