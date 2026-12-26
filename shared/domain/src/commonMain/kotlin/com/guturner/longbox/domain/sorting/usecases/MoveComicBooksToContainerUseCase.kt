package com.guturner.longbox.domain.sorting.usecases

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository
import com.guturner.longbox.domain.tasking.constants.AsyncTaskKind
import com.guturner.longbox.domain.tasking.repositories.AsyncTaskRunnerRepository
import kotlinx.coroutines.flow.first

/**
 * Files comics in a container as one task, which can be paused or stopped part way (FEAT-52). Callers check room first
 * with [CheckContainerRoomUseCase]; the server checks again.
 */
class MoveComicBooksToContainerUseCase(
    private val containerRepository: ContainerRepository,
    private val asyncTaskRunnerRepository: AsyncTaskRunnerRepository,
) {
    /**
     * The result for each comic tried; one the task was stopped before isn't there. [onTried] is told of each as it's
     * done.
     */
    suspend operator fun invoke(
        entryIds: Collection<ComicBookCollectionEntryId>,
        containerId: ContainerId,
        onTried: (ComicBookCollectionEntryId) -> Unit = {},
    ): Map<ComicBookCollectionEntryId, Result<ComicBookCollectionEntry>> {
        val containerName = containerRepository.observeContainers().first().firstOrNull { it.id == containerId }?.name
        return asyncTaskRunnerRepository.runEach(AsyncTaskKind.MOVE_COMICS, containerName, entryIds) { entryId ->
            containerRepository.moveComicBookCollectionEntryToContainer(entryId, containerId).also { onTried(entryId) }
        }
    }
}
