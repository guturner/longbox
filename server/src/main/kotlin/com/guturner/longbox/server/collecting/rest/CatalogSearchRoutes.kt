package com.guturner.longbox.server.collecting.rest

import com.guturner.longbox.contract.collecting.dtos.IssueSearchResponse
import com.guturner.longbox.contract.collecting.dtos.PublisherSearchResponse
import com.guturner.longbox.contract.collecting.dtos.SeriesSearchResponse
import com.guturner.longbox.contract.collecting.dtos.StoryArcSearchResponse
import com.guturner.longbox.contract.collecting.mappers.CatalogSearchMapper
import com.guturner.longbox.contract.collecting.mappers.ComicBookMapper
import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.common.ApplicationErrorDto
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogSearchRepository
import com.guturner.longbox.domain.collecting.usecases.SearchStoryArcsUseCase
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.server.common.API_RATE_LIMIT
import com.guturner.longbox.server.common.SESSION_AUTH
import com.guturner.longbox.server.common.respondOutcome
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route

/** Longest search text accepted; Metron names are far shorter, and this keeps junk off its API. */
internal const val MAX_SEARCH_QUERY_LENGTH = 100

/** Longest barcode accepted: 12 digits and a 5-digit add-on. */
internal const val MAX_BARCODE_LENGTH = 17

/** Longest issue number accepted, such as "1.MU" or "½"; Metron's allow 25 characters. */
internal const val MAX_ISSUE_NUMBER_LENGTH = 25

/**
 * Type-ahead search over the catalog, for building pull list entries and the arcs list. Arcs come from the story
 * arc catalogs `integrations.yml` lists (FEAT-45).
 */
fun Route.catalogSearchRoutes(
    search: ComicBookCatalogSearchRepository,
    searchStoryArcs: SearchStoryArcsUseCase,
) {
    authenticate(SESSION_AUTH) {
        rateLimit(API_RATE_LIMIT) {
            route("$API_V1/catalog") {
                get("publishers") {
                    val query = call.searchQuery() ?: return@get call.respondBadSearch()
                    call.respondOutcome(search.searchPublishers(query)) { publishers ->
                        PublisherSearchResponse(publishers.map(CatalogSearchMapper::asComicBookPublisherDto))
                    }
                }

                get("arcs") {
                    val query = call.searchQuery() ?: return@get call.respondBadSearch()
                    call.respondOutcome(searchStoryArcs(query)) { arcs -> StoryArcSearchResponse(arcs.map(CatalogSearchMapper::asStoryArcRefDto)) }
                }

                // The comics a scan the catalog couldn't match can be linked to by hand (FIX-93): by series and
                // number, or every issue the catalog lists under the scan's barcode (FIX-101).
                get("issues") {
                    call.request.queryParameters["barcode"]?.let { barcode ->
                        if (barcode.length > MAX_BARCODE_LENGTH || barcode.any { !it.isDigit() }) return@get call.respondBadSearch()
                        return@get call.respondOutcome(search.searchIssuesByBarcode(barcode)) { issues ->
                            IssueSearchResponse(issues.map(ComicBookMapper::asComicBookDto))
                        }
                    }
                    val seriesId = call.request.queryParameters["seriesId"]?.toLongOrNull() ?: return@get call.respondBadSearch()
                    val number = call.request.queryParameters["number"].orEmpty().trim()
                    if (number.length > MAX_ISSUE_NUMBER_LENGTH) return@get call.respondBadSearch()
                    call.respondOutcome(search.searchIssues(ComicBookSeriesId(seriesId), number)) { issues ->
                        IssueSearchResponse(issues.map(ComicBookMapper::asComicBookDto))
                    }
                }

                get("series") {
                    val query = call.searchQuery() ?: return@get call.respondBadSearch()
                    val publisherParameter = call.request.queryParameters["publisherId"]
                    val publisherId = publisherParameter?.let { it.toLongOrNull() ?: return@get call.respondBadSearch() }
                    call.respondOutcome(search.searchSeries(query, publisherId?.let(::PublisherId))) { series ->
                        SeriesSearchResponse(series.map(CatalogSearchMapper::asComicBookSeriesSummaryDto))
                    }
                }
            }
        }
    }
}

/** The trimmed `q` parameter (empty when absent), or null when it's too long to be a real name. */
private fun ApplicationCall.searchQuery(): String? = request.queryParameters["q"].orEmpty().trim().takeIf { it.length <= MAX_SEARCH_QUERY_LENGTH }

private suspend fun ApplicationCall.respondBadSearch() = respond(
    HttpStatusCode.BadRequest,
    ApplicationErrorDto("bad_request", "q must be at most $MAX_SEARCH_QUERY_LENGTH characters, publisherId and seriesId numbers, and barcode digits"),
)
