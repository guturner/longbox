package com.guturner.longbox.presentation.tagging.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.collecting.usecases.RefreshComicBookCollectionUseCase
import com.guturner.longbox.domain.collecting.usecases.ToggleUserStoryArcUseCase
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionQueryFilter
import com.guturner.longbox.domain.sorting.entities.StoryArcKey
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort
import com.guturner.longbox.domain.tagging.repositories.UserStoryArcRepository
import com.guturner.longbox.domain.tagging.usecases.DeleteUserStoryArcUseCase
import com.guturner.longbox.domain.tagging.usecases.SortUserStoryArcsUseCase
import com.guturner.longbox.presentation.common.UiMessage
import com.guturner.longbox.presentation.common.toUiMessage
import com.guturner.longbox.presentation.tagging.states.UserStoryArcRow
import com.guturner.longbox.presentation.tagging.states.UserStoryArcsState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The user's arcs list (FEAT-33): what's on it and how many comics each holds, and attaching arcs
 * to one comic or a whole selection. Attaching needs the server; once it's done the collection
 * refreshes, so the comics' badges and the arc filter catch up.
 */
class UserStoryArcsViewModel(
    private val userStoryArcRepository: UserStoryArcRepository,
    comicBookCollectionRepository: ComicBookCollectionRepository,
    private val toggleUserStoryArcUseCase: ToggleUserStoryArcUseCase,
    private val refreshComicBookCollectionUseCase: RefreshComicBookCollectionUseCase,
    /** Changes go through use cases; [userStoryArcRepository] is only read. */
    private val deleteUserStoryArcUseCase: DeleteUserStoryArcUseCase = DeleteUserStoryArcUseCase(userStoryArcRepository),
    private val sortUserStoryArcsUseCase: SortUserStoryArcsUseCase = SortUserStoryArcsUseCase(userStoryArcRepository),
) : ViewModel() {

    private data class Transient(
        val isLoading: Boolean = false,
        val message: UiMessage? = null,
        val busyArcIds: Set<UserStoryArcId> = emptySet(),
    )

    private val transient = MutableStateFlow(Transient())

    val state: StateFlow<UserStoryArcsState> = combine(
        userStoryArcRepository.observeArcs(),
        userStoryArcRepository.observeSort(),
        comicBookCollectionRepository.observeComicBookCollectionEntries(),
        transient,
    ) { arcs, sort, entries, t ->
        UserStoryArcsState(
            // The repository keeps the list by catalog name; it shows in the order the user chose (FIX-98).
            rows = arcs.sortedWith(sort.comparator).map { arc ->
                val inArc = ComicBookCollectionQueryFilter(storyArcs = setOf(StoryArcKey.of(arc)))
                UserStoryArcRow(arc, entries.count(inArc::matches))
            },
            isLoading = t.isLoading,
            message = t.message,
            busyArcIds = t.busyArcIds,
            sort = sort,
            attachedArcIds = entries.filter { it.userStoryArcs.isNotEmpty() }.associate { entry -> entry.id to entry.userStoryArcs.map { it.id }.toSet() },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserStoryArcsState(isLoading = true))

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            transient.update { it.copy(isLoading = true) }
            val result = userStoryArcRepository.refreshArcs()
            transient.update { it.copy(isLoading = false, message = (result as? Result.Failure)?.error?.toUiMessage() ?: it.message) }
        }
    }

    /**
     * Attaches the arc to all of [entryIds], or detaches it when they all have it already. [onDone] runs once it's
     * saved, so a selection can let go of the comics (FIX-94); on a failure it doesn't, and they stay picked to retry.
     */
    fun toggle(
        arcId: UserStoryArcId,
        entryIds: Collection<ComicBookCollectionEntryId>,
        onDone: () -> Unit = {},
    ) {
        if (entryIds.isEmpty()) return
        viewModelScope.launch {
            transient.update { it.copy(busyArcIds = it.busyArcIds + arcId) }
            val result = toggleUserStoryArcUseCase(arcId, entryIds)
            if (result is Result.Success) {
                refreshComicBookCollectionUseCase()
                onDone()
            }
            transient.update { t ->
                t.copy(busyArcIds = t.busyArcIds - arcId, message = (result as? Result.Failure)?.error?.toUiMessage() ?: t.message)
            }
        }
    }

    /** Takes the arc off the list and off every comic it was attached to. */
    fun delete(arc: UserStoryArc) {
        viewModelScope.launch {
            when (val result = deleteUserStoryArcUseCase(arc.id)) {
                is Result.Success -> {
                    refreshComicBookCollectionUseCase()
                    transient.update { it.copy(message = UiMessage("Removed ${arc.displayName} from your arcs.", isError = false)) }
                }

                is Result.Failure -> transient.update { it.copy(message = result.error.toUiMessage()) }
            }
        }
    }

    /** Orders the list [sort]'s way on every device (FIX-98). It shows at once, and goes back if it can't be saved. */
    fun sortBy(sort: UserStoryArcSort) {
        viewModelScope.launch {
            val result = sortUserStoryArcsUseCase(sort)
            (result as? Result.Failure)?.let { failure -> transient.update { it.copy(message = failure.error.toUiMessage()) } }
        }
    }

    fun dismissMessage() = transient.update { it.copy(message = null) }
}
