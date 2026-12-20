package com.guturner.longbox.server.tagging.rest

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.tagging.dtos.AttachUserStoryArcRequest
import com.guturner.longbox.contract.tagging.dtos.SaveUserStoryArcRequest
import com.guturner.longbox.contract.tagging.dtos.UserStoryArcListResponse
import com.guturner.longbox.contract.tagging.dtos.UserStoryArcSortDto
import com.guturner.longbox.contract.tagging.mappers.UserStoryArcMapper
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.server.common.API_RATE_LIMIT
import com.guturner.longbox.server.common.SESSION_AUTH
import com.guturner.longbox.server.common.respondError
import com.guturner.longbox.server.common.respondOutcome
import com.guturner.longbox.server.common.userId
import com.guturner.longbox.server.common.uuidOrNull
import com.guturner.longbox.server.common.uuidParameter
import com.guturner.longbox.server.tagging.services.UserStoryArcService
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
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

/** The account's list of story arcs, and attaching them to comics (FEAT-33). */
fun Route.userStoryArcRoutes(arcs: UserStoryArcService) {
    authenticate(SESSION_AUTH) {
        rateLimit(API_RATE_LIMIT) {
            route("$API_V1/story-arcs") {
                get {
                    val userId = call.userId()
                    val listed = when (val list = arcs.list(userId)) {
                        is Result.Success -> list.value
                        is Result.Failure -> return@get call.respondError(list.error)
                    }
                    // With the order the user chose (FIX-98), so a device has both from one request.
                    call.respondOutcome(arcs.sort(userId)) { sort ->
                        UserStoryArcListResponse(listed.map(UserStoryArcMapper::asUserStoryArcDto), sort?.let(UserStoryArcMapper::asUserStoryArcSortDto))
                    }
                }

                // FIX-98. Ktor matches the literal "sort" ahead of "{id}" below.
                put("sort") {
                    val sort = UserStoryArcMapper.asUserStoryArcSort(call.receive<UserStoryArcSortDto>())
                        ?: return@put call.respondError(ApplicationError.InvalidInput("Arcs can be sorted by name or alias."))
                    call.respondOutcome(arcs.saveSort(call.userId(), sort), UserStoryArcMapper::asUserStoryArcSortDto)
                }

                post {
                    val draft = call.receive<SaveUserStoryArcRequest>().asDraft() ?: return@post call.respondError(UNKNOWN_COLOR)
                    when (val result = arcs.create(call.userId(), draft)) {
                        is Result.Success -> call.respond(HttpStatusCode.Created, UserStoryArcMapper.asUserStoryArcDto(result.value))
                        is Result.Failure -> call.respondError(result.error)
                    }
                }

                put("{id}") {
                    val id = call.uuidParameter("id") ?: return@put call.respondError(ApplicationError.NotFound)
                    val draft = call.receive<SaveUserStoryArcRequest>().asDraft() ?: return@put call.respondError(UNKNOWN_COLOR)
                    call.respondOutcome(arcs.update(call.userId(), id, draft), UserStoryArcMapper::asUserStoryArcDto)
                }

                delete("{id}") {
                    val id = call.uuidParameter("id") ?: return@delete call.respondError(ApplicationError.NotFound)
                    call.respondDone(arcs.delete(call.userId(), id))
                }

                post("{id}/entries") {
                    val id = call.uuidParameter("id") ?: return@post call.respondError(ApplicationError.NotFound)
                    val entryIds = call.receive<AttachUserStoryArcRequest>().entryIds.map {
                        uuidOrNull(it) ?: return@post call.respondError(ApplicationError.InvalidInput("One of those comics hasn't synced yet."))
                    }
                    call.respondDone(arcs.attach(call.userId(), id, entryIds))
                }

                delete("{id}/entries/{entryId}") {
                    val id = call.uuidParameter("id") ?: return@delete call.respondError(ApplicationError.NotFound)
                    val entryId = call.uuidParameter("entryId") ?: return@delete call.respondError(ApplicationError.NotFound)
                    call.respondDone(arcs.detach(call.userId(), id, entryId))
                }
            }
        }
    }
}

private suspend fun ApplicationCall.respondDone(result: Result<Unit>) = when (result) {
    is Result.Success -> respond(HttpStatusCode.NoContent)
    is Result.Failure -> respondError(result.error)
}

/** The arc's fields as sent; null when the colour isn't one the app knows. */
private fun SaveUserStoryArcRequest.asDraft(): UserStoryArcDraft? = UserStoryArcMapper.asUserStoryArcDraft(this)

private val UNKNOWN_COLOR = ApplicationError.InvalidInput("That isn't one of the arc colours.")
