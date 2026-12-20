package com.guturner.longbox.server.pulling.rest

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.pulling.dtos.PullListChangesRequest
import com.guturner.longbox.contract.pulling.mappers.PullListMapper
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.pulling.entities.PullList
import com.guturner.longbox.server.common.API_RATE_LIMIT
import com.guturner.longbox.server.common.SESSION_AUTH
import com.guturner.longbox.server.common.respondError
import com.guturner.longbox.server.common.respondOutcome
import com.guturner.longbox.server.common.userId
import com.guturner.longbox.server.pulling.services.PullListService
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receive
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route

/** The account's pull list, so every device shows the same one. */
fun Route.pullListRoutes(pullList: PullListService) {
    authenticate(SESSION_AUTH) {
        rateLimit(API_RATE_LIMIT) {
            route("$API_V1/pull-list") {
                get {
                    call.respondOutcome(pullList.pullList(call.userId()), PullListMapper::asPullListResponse)
                }

                post("changes") {
                    val request = call.receive<PullListChangesRequest>()
                    if (request.changes.size > PullList.MAX_CHANGES) {
                        return@post call.respondError(ApplicationError.InvalidInput("Too many pull list changes at once."))
                    }
                    val changes = request.changes.map {
                        PullListMapper.asPullListChange(it) ?: return@post call.respondError(ApplicationError.InvalidInput("That release week isn't a date."))
                    }
                    call.respondOutcome(pullList.applyChanges(call.userId(), changes), PullListMapper::asPullListResponse)
                }
            }
        }
    }
}
