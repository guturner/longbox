package com.guturner.longbox.server.collecting.rest

import com.guturner.longbox.contract.collecting.dtos.AddComicBookRequest
import com.guturner.longbox.contract.collecting.dtos.CatalogLookupRequest
import com.guturner.longbox.contract.collecting.dtos.CollectionResponse
import com.guturner.longbox.contract.collecting.dtos.ComicBookAliasDto
import com.guturner.longbox.contract.collecting.dtos.LinkEntryRequest
import com.guturner.longbox.contract.collecting.dtos.ReleasesResponse
import com.guturner.longbox.contract.collecting.mappers.ComicBookCollectionEntryMapper
import com.guturner.longbox.contract.collecting.mappers.ComicBookMapper
import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.common.ApplicationErrorDto
import com.guturner.longbox.contract.common.MAX_RELEASE_PUBLISHERS
import com.guturner.longbox.contract.crediting.mappers.ComicBookCreatorMapper
import com.guturner.longbox.contract.scanning.dtos.ScanRequest
import com.guturner.longbox.contract.sorting.mappers.StoryArcMapper
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogRepository
import com.guturner.longbox.domain.collecting.usecases.EnrichComicBooksUseCase
import com.guturner.longbox.domain.collecting.usecases.FindStoryArcUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.server.collecting.services.ComicBookCollectionService
import com.guturner.longbox.server.common.API_RATE_LIMIT
import com.guturner.longbox.server.common.SESSION_AUTH
import com.guturner.longbox.server.common.respondError
import com.guturner.longbox.server.common.respondOutcome
import com.guturner.longbox.server.common.userId
import com.guturner.longbox.server.common.uuidOrNull
import com.guturner.longbox.server.common.uuidParameter
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route

/**
 * The collection, and catalog lookups. A comic's summary and story arcs come from the providers
 * `integrations.yml` lists ([enrichComicBooks]), and an arc from the catalog its id belongs to (FEAT-45).
 */
fun Route.comicBookCollectionRoutes(
    collection: ComicBookCollectionService,
    catalog: ComicBookCatalogRepository,
    enrichComicBooks: EnrichComicBooksUseCase,
    findStoryArc: FindStoryArcUseCase,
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
                        // Best effort: a container id that isn't one leaves the scan unsorted rather than refusing it.
                        targetContainerId = request.targetContainerId?.let(::uuidOrNull),
                    )
                    when (result) {
                        is Result.Success -> call.respond(HttpStatusCode.Accepted, ComicBookCollectionEntryMapper.asComicBookCollectionEntryDto(result.value))
                        is Result.Failure -> call.respondError(result.error)
                    }
                }

                // A comic found in the catalog by its title and number, with no barcode to scan (FEAT-55).
                post("comics") {
                    val request = call.receive<AddComicBookRequest>()
                    val result = collection.addWithoutBarcode(
                        userId = call.userId(),
                        comicId = request.comicId,
                        clientMutationId = request.clientMutationId,
                        targetContainerId = request.targetContainerId?.let(::uuidOrNull),
                    )
                    when (result) {
                        is Result.Success -> call.respond(HttpStatusCode.Created, ComicBookCollectionEntryMapper.asComicBookCollectionEntryDto(result.value))
                        is Result.Failure -> call.respondError(result.error)
                    }
                }

                // A scan the catalog couldn't match, linked to its comic by hand (FIX-93).
                put("{entryId}/link") {
                    val entryId = call.uuidParameter("entryId") ?: return@put call.respondError(ApplicationError.NotFound)
                    val request = call.receive<LinkEntryRequest>()
                    call.respondOutcome(collection.linkByHand(call.userId(), entryId, request.comicId)) {
                        ComicBookCollectionEntryMapper.asComicBookCollectionEntryDto(it)
                    }
                }

                delete("{entryId}/link") {
                    val entryId = call.uuidParameter("entryId") ?: return@delete call.respondError(ApplicationError.NotFound)
                    call.respondOutcome(collection.unlinkByHand(call.userId(), entryId)) {
                        ComicBookCollectionEntryMapper.asComicBookCollectionEntryDto(it)
                    }
                }

                // The Tasks screen pausing, resuming or stopping a scan's catalog lookup (FEAT-52).
                put("{entryId}/lookup") {
                    val entryId = call.uuidParameter("entryId") ?: return@put call.respondError(ApplicationError.NotFound)
                    val action = ComicBookCollectionEntryMapper.asCatalogLookupAction(call.receive<CatalogLookupRequest>())
                        ?: return@put call.respondError(ApplicationError.InvalidInput("Unknown lookup action."))
                    call.respondOutcome(collection.controlLookup(call.userId(), entryId, action)) {
                        ComicBookCollectionEntryMapper.asComicBookCollectionEntryDto(it)
                    }
                }

                // The user's own title and issue number for every copy of a comic (FEAT-48).
                put("comics/{comicId}/alias") {
                    val comicId = call.parameters["comicId"]?.toLongOrNull() ?: return@put call.respondError(ApplicationError.NotFound)
                    val request = call.receive<ComicBookAliasDto>()
                    val alias = ComicBookCollectionEntryMapper.asComicBookAlias(request)
                    call.respondOutcome(collection.saveAlias(call.userId(), comicId, alias)) {
                        ComicBookCollectionEntryMapper.asComicBookAliasDto(it)
                    }
                }

                delete("{entryId}") {
                    val entryId = call.uuidParameter("entryId") ?: return@delete call.respondError(ApplicationError.NotFound)
                    when (val result = collection.remove(call.userId(), entryId)) {
                        is Result.Success -> call.respond(HttpStatusCode.NoContent)
                        is Result.Failure -> call.respondError(result.error)
                    }
                }
            }

            route(API_V1) {
                get("comics/{id}") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: return@get call.respondError(ApplicationError.NotFound)
                    when (val found = catalog.findComicBookById(ComicBookId(id))) {
                        is Result.Success -> call.respond(ComicBookMapper.asComicBookDto(enrichComicBooks.fresh(found.value)))
                        is Result.Failure -> call.respondError(found.error)
                    }
                }
                get("creators/{id}") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: return@get call.respondError(ApplicationError.NotFound)
                    call.respondOutcome(catalog.findComicBookCreatorById(ComicBookCreatorId(id))) { ComicBookCreatorMapper.asComicBookCreatorDto(it) }
                }
                get("arcs/{id}") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: return@get call.respondError(ApplicationError.NotFound)
                    // No source is Metron's arc, as apps before FEAT-45 ask; an unknown one finds nothing.
                    val sourceName = call.request.queryParameters["source"]
                    val source = when (sourceName) {
                        null -> IntegrationId.METRON
                        else -> IntegrationId.parse(sourceName) ?: return@get call.respondError(ApplicationError.NotFound)
                    }
                    call.respondOutcome(findStoryArc(StoryArcId(id, source))) { StoryArcMapper.asStoryArcDto(it) }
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
