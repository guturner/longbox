package com.guturner.longbox.server.monitoring.rest

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.monitoring.mappers.ApiUsageMapper
import com.guturner.longbox.domain.monitoring.constants.ApiUsageRange
import com.guturner.longbox.server.common.API_RATE_LIMIT
import com.guturner.longbox.server.common.SESSION_AUTH
import com.guturner.longbox.server.monitoring.services.ApiUsageService
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get

/**
 * The server's outside API usage for the API Monitor (FEAT-40): any signed-in user of the server may look, since the
 * keys and limits are the server's, not theirs, and nothing in it is about anyone's collection.
 */
fun Route.apiUsageRoutes(usage: ApiUsageService) {
    authenticate(SESSION_AUTH) {
        rateLimit(API_RATE_LIMIT) {
            get("$API_V1/api-usage") {
                val range = call.request.queryParameters["range"]?.let { ApiUsageRange.of(it) ?: return@get call.respond(HttpStatusCode.BadRequest) }
                    ?: ApiUsageRange.DAY
                call.respond(ApiUsageMapper.asApiUsageResponse(usage.usage(range)))
            }
        }
    }
}
