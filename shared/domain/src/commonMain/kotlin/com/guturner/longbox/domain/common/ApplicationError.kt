package com.guturner.longbox.domain.common

import com.guturner.longbox.domain.scanning.constants.ComicBookBarcodeError

/** Errors use cases can produce. Adapters translate transport/HTTP failures into these. */
sealed interface ApplicationError {
    data class InvalidBarcode(val reason: ComicBookBarcodeError) : ApplicationError
    data object NotFound : ApplicationError
    data object Unauthorized : ApplicationError
    data class RateLimited(val retryAfterSeconds: Long?) : ApplicationError
    data object Offline : ApplicationError
    data class Unexpected(val message: String) : ApplicationError
}