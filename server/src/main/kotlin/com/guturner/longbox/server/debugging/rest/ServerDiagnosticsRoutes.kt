package com.guturner.longbox.server.debugging.rest

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.debugging.mappers.ServerDiagnosticsMapper
import com.guturner.longbox.server.common.API_RATE_LIMIT
import com.guturner.longbox.server.common.SESSION_AUTH
import com.guturner.longbox.server.debugging.services.ServerDiagnosticsService
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get

/** How the server is doing (#155), for any signed-in user of it: nothing in it is anyone's, or secret. */
fun Route.serverDiagnosticsRoutes(diagnostics: ServerDiagnosticsService) {
    authenticate(SESSION_AUTH) {
        rateLimit(API_RATE_LIMIT) {
            get("$API_V1/diagnostics") { call.respond(ServerDiagnosticsMapper.asServerDiagnosticsResponse(diagnostics.diagnose())) }
        }
    }
}
