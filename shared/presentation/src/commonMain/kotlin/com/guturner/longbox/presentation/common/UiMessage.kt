package com.guturner.longbox.presentation.common

import com.guturner.longbox.domain.common.ApplicationError

/** User-facing messages. Kept as plain text so every platform can render it the same way. */
data class UiMessage(
    val text: String,
    val isError: Boolean = true,
)

fun ApplicationError.toUiMessage(): UiMessage = when (this) {
    is ApplicationError.InvalidBarcode -> UiMessage(reason.message)

    is ApplicationError.NotFound -> UiMessage("Not found in the catalog yet.")

    is ApplicationError.Unauthorized -> UiMessage("Your session expired. Please sign in again.")

    is ApplicationError.RateLimited ->
        UiMessage("The comic catalog is busy" + (retryAfterSeconds?.let { "; retrying in about ${(it + 59) / 60} min." } ?: "."))

    is ApplicationError.Offline -> UiMessage("Can't reach the server. Is Tailscale connected?")

    is ApplicationError.InvalidInput -> UiMessage(message)

    is ApplicationError.Unexpected -> UiMessage("Something went wrong. Please try again.")
}
