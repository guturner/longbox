package com.guturner.longbox.server.common

import com.guturner.longbox.contract.common.ApplicationErrorDto
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.principal
import io.ktor.server.plugins.ratelimit.RateLimitName
import io.ktor.server.response.respond
import java.util.UUID

/** Rate limit shared by every signed-in API route. */
val API_RATE_LIMIT = RateLimitName("api")

/** The signed-in user; only call inside an authenticated route. */
fun ApplicationCall.userId(): UUID = principal<UserPrincipal>()!!.userId

suspend inline fun <T, reified R : Any> ApplicationCall.respondOutcome(
    outcome: Result<T>,
    map: (T) -> R,
) = when (outcome) {
    is Result.Success -> respond(map(outcome.value))
    is Result.Failure -> respondError(outcome.error)
}

suspend fun ApplicationCall.respondError(error: ApplicationError) {
    val (status, body) = when (error) {
        is ApplicationError.InvalidBarcode -> HttpStatusCode.UnprocessableEntity to ApplicationErrorDto("invalid_barcode", error.reason.message)

        ApplicationError.NotFound -> HttpStatusCode.NotFound to ApplicationErrorDto("not_found", "Not found")

        ApplicationError.Unauthorized -> HttpStatusCode.Unauthorized to ApplicationErrorDto("unauthorized", "Please sign in")

        is ApplicationError.RateLimited ->
            HttpStatusCode.TooManyRequests to
                ApplicationErrorDto("rate_limited", "Catalog is busy, try again shortly", error.retryAfterSeconds)

        ApplicationError.Offline -> HttpStatusCode.BadGateway to ApplicationErrorDto("upstream_unavailable", "Catalog is unreachable")

        // Our own validation messages, written for the user; nothing internal.
        is ApplicationError.InvalidInput -> HttpStatusCode.BadRequest to ApplicationErrorDto("bad_request", error.message)

        // Never echo internal detail to clients (OWASP Error Handling Cheat Sheet).
        is ApplicationError.Unexpected -> HttpStatusCode.BadGateway to ApplicationErrorDto("upstream_error", "Catalog error")
    }
    respond(status, body)
}

/**
 * [text] as the UUID the server keys its rows by; null when it isn't one. Ids arrive as text in paths and
 * bodies, and parsing them is the routes' job, so services only ever see ids that can exist.
 */
fun uuidOrNull(text: String): UUID? = runCatching { UUID.fromString(text) }.getOrNull()

/** The path parameter [name] as a UUID; null when it's missing or isn't one, which routes answer as not found. */
fun ApplicationCall.uuidParameter(name: String): UUID? = parameters[name]?.let(::uuidOrNull)
