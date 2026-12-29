package com.guturner.longbox.domain.session.results

import com.guturner.longbox.domain.common.ApplicationError

sealed interface ServerConnectionResult {
    data object Connected : ServerConnectionResult

    /** It's not the server this device has been using, so what's on the device doesn't belong there. */
    data object DifferentServer : ServerConnectionResult

    data class Failed(val error: ApplicationError) : ServerConnectionResult
}
