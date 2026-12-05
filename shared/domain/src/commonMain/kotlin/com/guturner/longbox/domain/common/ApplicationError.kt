package com.guturner.longbox.domain.common

import com.guturner.longbox.domain.scanning.constants.ComicBookBarcodeError

/** Errors use cases can produce. Adapters translate transport/HTTP failures into these. */
sealed interface ApplicationError {
    data class InvalidBarcode(val reason: ComicBookBarcodeError) : ApplicationError
    data object NotFound : ApplicationError
    data object Unauthorized : ApplicationError
    data class RateLimited(val retryAfterSeconds: Long?) : ApplicationError
    data object Offline : ApplicationError

    /** The request will never be accepted as sent (bad name, unknown kind, malformed id). [message] is safe to show the user. */
    data class InvalidInput(val message: String) : ApplicationError
    data class Unexpected(val message: String) : ApplicationError
}
