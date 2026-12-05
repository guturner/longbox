package com.guturner.longbox.server.collecting.rest

import com.guturner.longbox.contract.collecting.dtos.CollectionResponse
import com.guturner.longbox.contract.collecting.dtos.MAX_RELEASE_PUBLISHERS
import com.guturner.longbox.contract.collecting.dtos.ReleasesResponse
import com.guturner.longbox.contract.collecting.mappers.ComicBookCollectionEntryMapper
import com.guturner.longbox.contract.collecting.mappers.ComicBookMapper
import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.common.ApplicationErrorDto
import com.guturner.longbox.contract.crediting.mappers.ComicBookCreatorMapper
import com.guturner.longbox.contract.scanning.dtos.ScanRequest
import com.guturner.longbox.contract.sorting.mappers.StoryArcMapper
import com.guturner.longbox.domain.collecting.entities.CalendarDate
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogRepository
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.server.collecting.services.ComicBookCollectionService
import com.guturner.longbox.server.common.SESSION_AUTH
import com.guturner.longbox.server.common.UserPrincipal
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.plugins.ratelimit.RateLimitName
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import java.util.UUID

val API_RATE_LIMIT = RateLimitName("api")

fun Route.comicBookCollectionRoutes(
    collection: ComicBookCollectionService,
    catalog: ComicBookCatalogRepository,
) {
    authenticate(SESSION_AUTH) {
        rateLimit(API_RATE_LIMIT) {
            route("$API_V1/collection") {
                get {
                    val entries = collection.list(call.userId())
                    call.respond(CollectionResponse(entries.map(ComicBookCollectionEntryMapper::asComicBookCollectionEntryDto)))
                }

                post("scans") {
                    val request = call.receive<ScanRequest>()
                    val result = collection.queueAddScan(
                        userId = call.userId(),
                        barcode = request.code,
                        addOn = request.addOn,
                        clientMutationId = request.clientMutationId,
                        scannedAtEpochMillis = request.scannedAtEpochMillis,
                        targetContainerId = request.targetContainerId,
                    )
                    when (result) {
                        is Result.Success -> call.respond(HttpStatusCode.Accepted, ComicBookCollectionEntryMapper.asComicBookCollectionEntryDto(result.value))
                        is Result.Failure -> call.respondError(result.error)
                    }
                }

                delete("{entryId}") {
                    when (val result = collection.remove(call.userId(), call.parameters["entryId"].orEmpty())) {
                        is Result.Success -> call.respond(HttpStatusCode.NoContent)
                        is Result.Failure -> call.respondError(result.error)
                    }
                }
            }

            route(API_V1) {
                get("comics/{id}") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: return@get call.respondError(ApplicationError.NotFound)
                    call.respondOutcome(catalog.findComicBookById(ComicBookId(id))) { ComicBookMapper.asComicBookDto(it) }
                }
                get("creators/{id}") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: return@get call.respondError(ApplicationError.NotFound)
                    call.respondOutcome(catalog.findComicBookCreatorById(ComicBookCreatorId(id))) { ComicBookCreatorMapper.asComicBookCreatorDto(it) }
                }
                get("arcs/{id}") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: return@get call.respondError(ApplicationError.NotFound)
                    call.respondOutcome(catalog.findStoryArcById(StoryArcId(id))) { StoryArcMapper.asStoryArcDto(it) }
                }
                get("releases") {
                    val from = call.request.queryParameters["from"]?.let(CalendarDate::parse)
                    val to = call.request.queryParameters["to"]?.let(CalendarDate::parse)
                    if (from == null || to == null || to < from || to.epochDay - from.epochDay > 13) {
                        return@get call.respond(
                            HttpStatusCode.BadRequest,
                            ApplicationErrorDto("bad_request", "from/to must be ISO dates at most 2 weeks apart"),
                        )
                    }
                    val publishers = call.request.queryParameters.getAll("publisher").orEmpty()
                        .map(String::trim)
                        .filter(String::isNotEmpty)
                        .toSet()
                    if (publishers.size > MAX_RELEASE_PUBLISHERS || publishers.any { it.length > MAX_SEARCH_QUERY_LENGTH }) {
                        return@get call.respond(
                            HttpStatusCode.BadRequest,
                            ApplicationErrorDto("bad_request", "at most $MAX_RELEASE_PUBLISHERS publishers per request"),
                        )
                    }
                    call.respondOutcome(catalog.findComicBookReleasesInRange(from, to, publishers)) { comics ->
                        ReleasesResponse(from.toString(), to.toString(), comics.map(ComicBookMapper::asComicBookDto))
                    }
                }
            }
        }
    }
}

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
