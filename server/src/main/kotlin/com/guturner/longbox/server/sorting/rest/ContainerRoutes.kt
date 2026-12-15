package com.guturner.longbox.server.sorting.rest

import com.guturner.longbox.contract.collecting.mappers.ComicBookCollectionEntryMapper
import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.sorting.dtos.ContainerListResponse
import com.guturner.longbox.contract.sorting.dtos.CreateContainerRequest
import com.guturner.longbox.contract.sorting.dtos.LibrarySortDto
import com.guturner.longbox.contract.sorting.dtos.MoveComicBookCollectionEntryToContainerRequest
import com.guturner.longbox.contract.sorting.dtos.MoveComicBookDividerRequest
import com.guturner.longbox.contract.sorting.dtos.RenameContainerRequest
import com.guturner.longbox.contract.sorting.dtos.ReorderContainersRequest
import com.guturner.longbox.contract.sorting.dtos.SaveComicBookDividerRequest
import com.guturner.longbox.contract.sorting.dtos.UpdateContainerEntrySortRequest
import com.guturner.longbox.contract.sorting.dtos.UpdateContainerLabelRequest
import com.guturner.longbox.contract.sorting.dtos.UpdateContainerLayoutRequest
import com.guturner.longbox.contract.sorting.mappers.ContainerMapper
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.labeling.constants.ContainerLabelLogo
import com.guturner.longbox.domain.labeling.constants.ContainerLabelTextPosition
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.server.common.API_RATE_LIMIT
import com.guturner.longbox.server.common.SESSION_AUTH
import com.guturner.longbox.server.common.respondError
import com.guturner.longbox.server.common.userId
import com.guturner.longbox.server.sorting.services.ContainerService
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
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
                    val userId = call.userId()
                    val list = containers.list(userId)
                    // With the library's order (FIX-99), so a device has both from one request.
                    val librarySort = when (val sort = containers.librarySort(userId)) {
                        is Result.Success -> sort.value
                        is Result.Failure -> return@get call.respondError(sort.error)
                    }
                    call.respond(ContainerListResponse(list.map(ContainerMapper::asContainerDto), LibrarySortDto(ContainerMapper.asEntrySortDtos(librarySort))))
                }

                // FIX-99: the whole library's order, the same on every device.
                put("library-sort") {
                    val request = call.receive<LibrarySortDto>()
                    when (val result = containers.updateLibrarySort(call.userId(), request.levels)) {
                        is Result.Success -> call.respond(LibrarySortDto(ContainerMapper.asEntrySortDtos(result.value)))
                        is Result.Failure -> call.respondError(result.error)
                    }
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

                put("{id}/entry-sort") {
                    val request = call.receive<UpdateContainerEntrySortRequest>()
                    when (val result = containers.updateEntrySort(call.userId(), call.parameters["id"].orEmpty(), request.levels)) {
                        is Result.Success -> call.respond(ContainerMapper.asContainerDto(result.value))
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

                // Dividers between a box's comics (FEAT-47); each change answers the box as it now stands.
                post("{id}/dividers") {
                    val request = call.receive<SaveComicBookDividerRequest>()
                    when (val result = containers.addDivider(call.userId(), call.parameters["id"].orEmpty(), request)) {
                        is Result.Success -> call.respond(HttpStatusCode.Created, ContainerMapper.asContainerDto(result.value))
                        is Result.Failure -> call.respondError(result.error)
                    }
                }

                put("{id}/dividers/{dividerId}") {
                    val request = call.receive<SaveComicBookDividerRequest>()
                    val result = containers.updateDivider(call.userId(), call.parameters["id"].orEmpty(), call.parameters["dividerId"].orEmpty(), request)
                    call.respondContainer(result)
                }

                put("{id}/dividers/{dividerId}/position") {
                    val request = call.receive<MoveComicBookDividerRequest>()
                    val containerId = call.parameters["id"].orEmpty()
                    call.respondContainer(containers.moveDivider(call.userId(), containerId, call.parameters["dividerId"].orEmpty(), request.position))
                }

                delete("{id}/dividers/{dividerId}") {
                    call.respondContainer(containers.removeDivider(call.userId(), call.parameters["id"].orEmpty(), call.parameters["dividerId"].orEmpty()))
                }
            }
        }
    }
}

private suspend fun ApplicationCall.respondContainer(result: Result<Container>) = when (result) {
    is Result.Success -> respond(ContainerMapper.asContainerDto(result.value))
    is Result.Failure -> respondError(result.error)
}
