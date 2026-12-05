package com.guturner.longbox.presentation.collecting.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.usecases.RefreshComicBookCollectionUseCase
import com.guturner.longbox.domain.collecting.usecases.RemoveComicBookFromCollectionUseCase
import com.guturner.longbox.domain.collecting.usecases.ViewComicBookCollectionUseCase
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.session.repositories.SyncRepository
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSort
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionQuery
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionQueryFilter
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository
import com.guturner.longbox.presentation.collecting.states.ComicBookCollectionState
import com.guturner.longbox.presentation.common.UiMessage
import com.guturner.longbox.presentation.common.toUiMessage
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ComicBookCollectionViewModel(
    viewComicBookCollectionUseCase: ViewComicBookCollectionUseCase,
    private val refreshComicBookCollectionUseCase: RefreshComicBookCollectionUseCase,
    private val removeComicBookFromCollectionUseCase: RemoveComicBookFromCollectionUseCase,
    syncRepository: SyncRepository,
    private val containerRepository: ContainerRepository? = null,
) : ViewModel() {

    private val query = MutableStateFlow(ComicBookCollectionQuery())
    private val transient = MutableStateFlow(Transient())
    private val selectedUserSort = MutableStateFlow<ComicBookCollectionSortSpec?>(null)

    private data class Transient(
        val isRefreshing: Boolean = false,
        val message: UiMessage? = null,
        val selectedEntries: List<ComicBookCollectionEntryId> = emptyList(),
        val pendingMoves: Map<ComicBookCollectionEntryId, ContainerId> = emptyMap(),
    )

    val state: StateFlow<ComicBookCollectionState> =
        combine(viewComicBookCollectionUseCase(query), query, transient, syncRepository.state, selectedUserSort) { view, q, t, syncState, userSort ->
            val entries = userSort?.comparator()?.let { view.entries.sortedWith(it) } ?: view.entries
            ComicBookCollectionState(
                comicBookCollectionEntries = entries,
                facets = view.facets,
                query = q,
                totalInCollection = view.totalInCollection,
                pendingCount = entries.count { it.state == ComicBookCollectionEntryLifecycleState.PENDING },
                isRefreshing = t.isRefreshing,
                message = t.message,
                sync = syncState,
                userSortSpec = userSort,
                selectedEntries = t.selectedEntries,
                pendingMoveEntries = t.pendingMoves.keys,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ComicBookCollectionState())

    init {
        refresh()
        // Pending scans resolve server-side at the catalog's pace; poll gently until they settle.
        viewModelScope.launch {
            // Only while home: when roaming, the repository's own probe loop handles reconnection.
            state.map { current ->
                current.sync.isServerReachable &&
                    current.comicBookCollectionEntries.any { e -> e.state == ComicBookCollectionEntryLifecycleState.PENDING && !e.isQueuedOnDevice }
            }
                .distinctUntilChanged().collectLatest { hasPending ->
                    while (hasPending) {
                        delay(POLL_INTERVAL_MS)
                        refreshComicBookCollectionUseCase()
                    }
                }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            transient.update { it.copy(isRefreshing = true) }
            val result = refreshComicBookCollectionUseCase()
            transient.update { it.copy(isRefreshing = false, message = (result as? Result.Failure)?.error?.toUiMessage()) }
        }
    }

    fun setText(text: String) = updateFilter { it.copy(text = text) }
    fun toggleSeries(id: ComicBookSeriesId) = updateFilter { it.copy(seriesIds = it.seriesIds.toggle(id)) }
    fun togglePublisher(id: PublisherId) = updateFilter { it.copy(publisherIds = it.publisherIds.toggle(id)) }
    fun toggleWriter(id: ComicBookCreatorId) = updateFilter { it.copy(writerIds = it.writerIds.toggle(id)) }
    fun toggleArtist(id: ComicBookCreatorId) = updateFilter { it.copy(artistIds = it.artistIds.toggle(id)) }
    fun toggleStoryArc(id: StoryArcId) = updateFilter { it.copy(storyArcIds = it.storyArcIds.toggle(id)) }
    fun toggleContainer(id: ContainerId) = updateFilter { it.copy(containerIds = it.containerIds.toggle(id)) }
    fun clearFilters() = updateFilter { ComicBookCollectionQueryFilter() }
    fun setSort(sort: ComicBookCollectionSort) = query.update { it.copy(sort = sort) }

    /** Deep links from the detail screens ("show everything by this writer in my library"). */
    fun showOnly(filter: ComicBookCollectionQueryFilter) = updateFilter { filter }

    fun remove(id: ComicBookCollectionEntryId) {
        viewModelScope.launch {
            val result = removeComicBookFromCollectionUseCase(id)
            if (result is Result.Failure) transient.update { it.copy(message = result.error.toUiMessage()) }
        }
    }

    fun removeAllUnresolved() {
        val unresolved = state.value.comicBookCollectionEntries.filter { it.comicBook == null }.map { it.id }
        unresolved.forEach { id ->
            viewModelScope.launch { removeComicBookFromCollectionUseCase(id) }
        }
    }

    fun moveToContainer(
        comicBookCollectionEntryId: ComicBookCollectionEntryId,
        containerId: ContainerId,
    ) {
        viewModelScope.launch {
            val result = containerRepository?.moveComicBookCollectionEntryToContainer(comicBookCollectionEntryId, containerId)
            if (result is Result.Failure) {
                transient.update { it.copy(message = result.error.toUiMessage()) }
            } else {
                containerRepository?.refreshContainers()
                refreshComicBookCollectionUseCase()
            }
        }
    }

    fun createContainerAndMove(
        name: String,
        kind: ContainerKind,
        comicBookCollectionEntryId: ComicBookCollectionEntryId,
    ) {
        viewModelScope.launch {
            val created = containerRepository?.createContainer(name, kind) ?: return@launch
            if (created is Result.Failure) {
                transient.update { it.copy(message = created.error.toUiMessage()) }
                return@launch
            }
            val moved = containerRepository.moveComicBookCollectionEntryToContainer(comicBookCollectionEntryId, (created as Result.Success).value.id)
            if (moved is Result.Failure) {
                transient.update { it.copy(message = moved.error.toUiMessage()) }
            } else {
                containerRepository.refreshContainers()
                refreshComicBookCollectionUseCase()
            }
        }
    }

    fun removeFromContainer(comicBookCollectionEntryId: ComicBookCollectionEntryId) {
        viewModelScope.launch {
            val result = containerRepository?.removeComicBookCollectionEntryFromContainer(comicBookCollectionEntryId)
            if (result is Result.Failure) {
                transient.update { it.copy(message = result.error.toUiMessage()) }
            } else {
                containerRepository?.refreshContainers()
                refreshComicBookCollectionUseCase()
            }
        }
    }

    fun applyUserSort(spec: ComicBookCollectionSortSpec?) {
        selectedUserSort.value = spec
    }

    fun saveEntryOrder(containerId: ContainerId) {
        val ids = state.value.comicBookCollectionEntries.map { it.id }
        viewModelScope.launch {
            val result = containerRepository?.reorderComicBookCollectionEntriesInContainer(containerId, ids)
            if (result is Result.Failure) transient.update { it.copy(message = result.error.toUiMessage()) }
        }
    }

    fun dismissMessage() = transient.update { it.copy(message = null) }

    fun enterSelectionMode(id: ComicBookCollectionEntryId) = transient.update { it.copy(selectedEntries = listOf(id)) }

    fun toggleSelection(id: ComicBookCollectionEntryId) = transient.update {
        val newSelected = if (id in it.selectedEntries) {
            it.selectedEntries.filter { e -> e != id }
        } else {
            it.selectedEntries + id
        }
        it.copy(selectedEntries = newSelected)
    }

    fun clearSelection() = transient.update { it.copy(selectedEntries = emptyList()) }

    /**
     * Immediately marks all selected entries as in-flight (grayed out in UI),
     * fires moves concurrently, and refreshes containers once all complete.
     */
    fun moveSelectedTo(containerId: ContainerId) {
        val toMove = transient.value.selectedEntries.toSet()
        if (toMove.isEmpty()) return
        transient.update { t ->
            t.copy(
                selectedEntries = emptyList(),
                pendingMoves = t.pendingMoves + toMove.associateWith { containerId },
            )
        }
        viewModelScope.launch {
            val results = toMove.map { entryId ->
                async {
                    val result = containerRepository?.moveComicBookCollectionEntryToContainer(entryId, containerId)
                    transient.update { t -> t.copy(pendingMoves = t.pendingMoves - entryId) }
                    result
                }
            }.awaitAll()
            val anyFailed = results.any { it is Result.Failure }
            if (anyFailed) {
                transient.update { it.copy(message = UiMessage("Failed to move some comics")) }
            }
            containerRepository?.refreshContainers()
            refreshComicBookCollectionUseCase()
        }
    }

    private fun updateFilter(change: (ComicBookCollectionQueryFilter) -> ComicBookCollectionQueryFilter) = query.update { it.copy(filter = change(it.filter)) }

    private fun <T> Set<T>.toggle(item: T): Set<T> = if (item in this) this - item else this + item

    private companion object {
        const val POLL_INTERVAL_MS = 5_000L
    }
}
