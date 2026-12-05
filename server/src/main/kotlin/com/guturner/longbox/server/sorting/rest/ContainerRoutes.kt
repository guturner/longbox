package com.guturner.longbox.server.sorting.rest

import com.guturner.longbox.contract.collecting.dtos.ReorderComicBookEntriesRequest
import com.guturner.longbox.contract.collecting.mappers.ComicBookCollectionEntryMapper
import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.sorting.dtos.ContainerListResponse
import com.guturner.longbox.contract.sorting.dtos.CreateContainerRequest
import com.guturner.longbox.contract.sorting.dtos.MoveComicBookCollectionEntryToContainerRequest
import com.guturner.longbox.contract.sorting.dtos.RenameContainerRequest
import com.guturner.longbox.contract.sorting.dtos.ReorderContainersRequest
import com.guturner.longbox.contract.sorting.dtos.UpdateContainerLabelRequest
import com.guturner.longbox.contract.sorting.dtos.UpdateContainerLayoutRequest
import com.guturner.longbox.contract.sorting.mappers.ContainerMapper
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.labeling.constants.ContainerLabelLogo
import com.guturner.longbox.domain.labeling.constants.ContainerLabelTextPosition
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.server.collecting.rest.API_RATE_LIMIT
import com.guturner.longbox.server.collecting.rest.respondError
import com.guturner.longbox.server.collecting.rest.userId
import com.guturner.longbox.server.common.SESSION_AUTH
import com.guturner.longbox.server.sorting.services.ContainerService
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
                    call.respond(ContainerListResponse(list.map(ContainerMapper::asContainerDto)))
                }

                put("order") {
                    val request = call.receive<ReorderContainersRequest>()
                    when (val result = containers.reorderContainers(call.userId(), request.containerIds)) {
                        is Result.Success -> call.respond(HttpStatusCode.NoContent)
                        is Result.Failure -> call.respondError(result.error)
                    }
                }

                put("layout") {
                    val request = call.receive<UpdateContainerLayoutRequest>()
                    when (val result = containers.updateLayout(call.userId(), request.slots, request.onlyIfUnarranged)) {
                        is Result.Success -> call.respond(ContainerListResponse(result.value.map(ContainerMapper::asContainerDto)))
                        is Result.Failure -> call.respondError(result.error)
                    }
                }

                post {
                    val request = call.receive<CreateContainerRequest>()
                    val kind = ContainerKind.entries.firstOrNull { it.name == request.kind }
                        ?: return@post call.respondError(ApplicationError.InvalidInput("Unknown container kind."))
                    when (val result = containers.create(call.userId(), request.name, kind, request.clientMutationId)) {
                        is Result.Success -> call.respond(HttpStatusCode.Created, ContainerMapper.asContainerDto(result.value))
                        is Result.Failure -> call.respondError(result.error)
                    }
                }

                patch("{id}") {
                    val request = call.receive<RenameContainerRequest>()
                    when (val result = containers.rename(call.userId(), call.parameters["id"].orEmpty(), request.name)) {
                        is Result.Success -> call.respond(ContainerMapper.asContainerDto(result.value))
                        is Result.Failure -> call.respondError(result.error)
                    }
                }

                patch("{id}/label") {
                    val request = call.receive<UpdateContainerLabelRequest>()
                    val logo = request.logo?.let { slug ->
                        ContainerLabelLogo.entries.firstOrNull { it.name == slug }
                            ?: return@patch call.respondError(ApplicationError.InvalidInput("Unknown label logo."))
                    }
                    val label = logo?.let {
                        ContainerLabel(
                            logo = it,
                            text = request.text ?: "",
                            textPosition = request.textPosition?.let { pos ->
                                ContainerLabelTextPosition.entries.firstOrNull { e -> e.name == pos }
                            } ?: ContainerLabelTextPosition.NONE,
                            showInQr = request.showInQr,
                        )
                    }
                    when (val result = containers.updateLabel(call.userId(), call.parameters["id"].orEmpty(), label)) {
                        is Result.Success -> call.respond(ContainerMapper.asContainerDto(result.value))
                        is Result.Failure -> call.respondError(result.error)
                    }
                }

                delete("{id}") {
                    when (val result = containers.delete(call.userId(), call.parameters["id"].orEmpty())) {
                        is Result.Success -> call.respond(HttpStatusCode.NoContent)
                        is Result.Failure -> call.respondError(result.error)
                    }
                }

                put("{containerId}/entries/order") {
                    val request = call.receive<ReorderComicBookEntriesRequest>()
                    when (val result = containers.reorderEntries(call.userId(), call.parameters["containerId"].orEmpty(), request.entryIds)) {
                        is Result.Success -> call.respond(HttpStatusCode.NoContent)
                        is Result.Failure -> call.respondError(result.error)
                    }
                }

                post("{containerId}/entries") {
                    val request = call.receive<MoveComicBookCollectionEntryToContainerRequest>()
                    when (val result = containers.moveComicBookCollectionEntry(call.userId(), request.entryId, call.parameters["containerId"].orEmpty())) {
                        is Result.Success -> call.respond(ComicBookCollectionEntryMapper.asComicBookCollectionEntryDto(result.value))
                        is Result.Failure -> call.respondError(result.error)
                    }
                }

                delete("{containerId}/entries/{id}") {
                    when (val result = containers.removeComicBookCollectionEntryFromContainer(call.userId(), call.parameters["id"].orEmpty())) {
                        is Result.Success -> call.respond(HttpStatusCode.NoContent)
                        is Result.Failure -> call.respondError(result.error)
                    }
                }
            }
        }
    }
}
