package com.guturner.longbox.server.api

import com.guturner.longbox.contract.API_V1
import com.guturner.longbox.contract.ContainerListResponse
import com.guturner.longbox.contract.ContractMapper
import com.guturner.longbox.contract.CreateContainerRequest
import com.guturner.longbox.contract.MoveToContainerRequest
import com.guturner.longbox.contract.RenameContainerRequest
import com.guturner.longbox.contract.ReorderContainersRequest
import com.guturner.longbox.contract.ReorderEntriesRequest
import com.guturner.longbox.contract.UpdateContainerLabelRequest
import com.guturner.longbox.domain.model.ContainerKind
import com.guturner.longbox.domain.model.ContainerLabel
import com.guturner.longbox.domain.model.ContainerLogoSlug
import com.guturner.longbox.domain.model.LabelTextPosition
import com.guturner.longbox.domain.model.DomainError
import com.guturner.longbox.domain.model.Outcome
import com.guturner.longbox.server.collection.ContainerService
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route

fun Route.containerRoutes(containers: ContainerService) {
    authenticate(SESSION_AUTH) {
        rateLimit(API_RATE_LIMIT) {
            route("$API_V1/containers") {
                get {
                    val list = containers.list(call.userId())
                    call.respond(ContainerListResponse(list.map(ContractMapper::asContainerDto)))
                }

                put("order") {
                    val request = call.receive<ReorderContainersRequest>()
                    when (val result = containers.reorderContainers(call.userId(), request.containerIds)) {
                        is Outcome.Success -> call.respond(HttpStatusCode.NoContent)
                        is Outcome.Failure -> call.respondError(result.error)
                    }
                }

                post {
                    val request = call.receive<CreateContainerRequest>()
                    val kind = ContainerKind.entries.firstOrNull { it.name == request.kind }
                        ?: return@post call.respondError(DomainError.Unexpected("invalid kind"))
                    when (val result = containers.create(call.userId(), request.name, kind, request.clientMutationId)) {
                        is Outcome.Success -> call.respond(HttpStatusCode.Created, ContractMapper.asContainerDto(result.value))
                        is Outcome.Failure -> call.respondError(result.error)
                    }
                }

                patch("{id}") {
                    val request = call.receive<RenameContainerRequest>()
                    when (val result = containers.rename(call.userId(), call.parameters["id"].orEmpty(), request.name)) {
                        is Outcome.Success -> call.respond(ContractMapper.asContainerDto(result.value))
                        is Outcome.Failure -> call.respondError(result.error)
                    }
                }

                patch("{id}/label") {
                    val request = call.receive<UpdateContainerLabelRequest>()
                    val logo = request.logo?.let { slug ->
                        ContainerLogoSlug.entries.firstOrNull { it.name == slug }
                            ?: return@patch call.respondError(DomainError.Unexpected("invalid logo slug"))
                    }
                    val label = logo?.let {
                        ContainerLabel(
                            logoSlug = it,
                            text = request.text ?: "",
                            textPosition = request.textPosition?.let { pos ->
                                LabelTextPosition.entries.firstOrNull { e -> e.name == pos }
                            } ?: LabelTextPosition.NONE,
                            showInQr = request.showInQr,
                        )
                    }
                    when (val result = containers.updateLabel(call.userId(), call.parameters["id"].orEmpty(), label)) {
                        is Outcome.Success -> call.respond(ContractMapper.asContainerDto(result.value))
                        is Outcome.Failure -> call.respondError(result.error)
                    }
                }

                delete("{id}") {
                    when (val result = containers.delete(call.userId(), call.parameters["id"].orEmpty())) {
                        is Outcome.Success -> call.respond(HttpStatusCode.NoContent)
                        is Outcome.Failure -> call.respondError(result.error)
                    }
                }

                put("{containerId}/entries/order") {
                    val request = call.receive<ReorderEntriesRequest>()
                    when (val result = containers.reorderEntries(call.userId(), call.parameters["containerId"].orEmpty(), request.entryIds)) {
                        is Outcome.Success -> call.respond(HttpStatusCode.NoContent)
                        is Outcome.Failure -> call.respondError(result.error)
                    }
                }

                post("{containerId}/entries") {
                    val request = call.receive<MoveToContainerRequest>()
                    when (val result = containers.moveEntry(call.userId(), request.entryId, call.parameters["containerId"].orEmpty())) {
                        is Outcome.Success -> call.respond(ContractMapper.asEntryDto(result.value))
                        is Outcome.Failure -> call.respondError(result.error)
                    }
                }

                delete("{containerId}/entries/{id}") {
                    when (val result = containers.removeFromContainer(call.userId(), call.parameters["id"].orEmpty())) {
                        is Outcome.Success -> call.respond(HttpStatusCode.NoContent)
                        is Outcome.Failure -> call.respondError(result.error)
                    }
                }
            }
        }
    }
}
