package com.guturner.longbox.domain.sorting.usecases

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookDividerDraft
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository
import com.guturner.longbox.domain.sorting.results.ContainerRoom
import kotlinx.coroutines.flow.first

/**
 * Puts a new divider in a box, or saves changes to one already there ([dividerId] set) (FEAT-47). A divider takes the
 * room of one comic, so a full box refuses a new one; stacks have no dividers. The server checks the same.
 */
class SaveComicBookDividerUseCase(
    private val containerRepository: ContainerRepository,
    private val checkContainerRoomUseCase: CheckContainerRoomUseCase,
) {
    /** [position]: where a new divider goes among everything in the box; ignored for changes. */
    suspend operator fun invoke(
        containerId: ContainerId,
        draft: ComicBookDividerDraft,
        position: Int = 0,
        dividerId: ComicBookDividerId? = null,
    ): Result<Container> {
        draft.problem?.let { return Result.Failure(ApplicationError.InvalidInput(it)) }
        val divider = draft.trimmed()
        if (dividerId != null) return containerRepository.updateDivider(containerId, dividerId, divider)

        val container = containerRepository.observeContainers().first().firstOrNull { it.id == containerId }
        if (container?.kind == ContainerKind.STACK) return Result.Failure(ApplicationError.InvalidInput("Dividers go in boxes, not stacks."))
        val room = checkContainerRoomUseCase(containerId, newComics = 1)
        if (room is ContainerRoom.Full) {
            return Result.Failure(ApplicationError.InvalidInput("${room.container.name} is full, so there's no room for a divider."))
        }
        return containerRepository.addDivider(containerId, divider, position.coerceAtLeast(0))
    }
}
