package com.guturner.longbox.presentation.common

import com.guturner.longbox.domain.common.Result

sealed interface Loadable<out T> {
    data object Loading : Loadable<Nothing>
    data class Ready<T>(val value: T) : Loadable<T>
    data class Failed(val message: UiMessage) : Loadable<Nothing>
}

internal fun <T> Result<T>.toLoadable(): Loadable<T> = when (this) {
    is Result.Success -> Loadable.Ready(value)
    is Result.Failure -> Loadable.Failed(error.toUiMessage())
}
