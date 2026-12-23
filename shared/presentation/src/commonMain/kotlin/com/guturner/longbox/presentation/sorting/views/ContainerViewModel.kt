package com.guturner.longbox.presentation.sorting.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.usecases.RefreshComicBookCollectionUseCase
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.session.entities.SyncState
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.CollectionSearch
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.entities.StoryArcAliases
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository
import com.guturner.longbox.domain.sorting.usecases.ArrangeShelvesUseCase
import com.guturner.longbox.domain.sorting.usecases.CreateContainerUseCase
import com.guturner.longbox.domain.sorting.usecases.DeleteContainerUseCase
import com.guturner.longbox.domain.sorting.usecases.LabelContainerUseCase
import com.guturner.longbox.domain.sorting.usecases.RenameContainerUseCase
import com.guturner.longbox.presentation.common.UiMessage
import com.guturner.longbox.presentation.common.toUiMessage
import com.guturner.longbox.presentation.sorting.states.ContainerState
import com.guturner.longbox.presentation.sorting.states.SearchState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ContainerViewModel(
    private val containersRepository: ContainerRepository,
    observeComicBookCollectionEntries: Flow<List<ComicBookCollectionEntry>>,
    /** The user's arc aliases, which the search matches too (FEAT-46). */
    arcAliases: Flow<StoryArcAliases> = flowOf(StoryArcAliases.NONE),
    /** Changes to the shelves go through use cases; [containersRepository] is only read. */
    private val createContainerUseCase: CreateContainerUseCase = CreateContainerUseCase(containersRepository),
    private val renameContainerUseCase: RenameContainerUseCase = RenameContainerUseCase(containersRepository),
    private val deleteContainerUseCase: DeleteContainerUseCase = DeleteContainerUseCase(containersRepository),
    private val labelContainerUseCase: LabelContainerUseCase = LabelContainerUseCase(containersRepository),
    private val arrangeShelvesUseCase: ArrangeShelvesUseCase = ArrangeShelvesUseCase(containersRepository),
    /** How far the library has synced, to tell a container that's still syncing from an empty one (FIX-102). */
    private val syncState: Flow<SyncState> = flowOf(SyncState(isServerReachable = false, pendingChanges = 0, lastSyncedAtEpochMillis = null)),
    /** Fetches the library again when the containers turn out to be ahead of it (FIX-102); null leaves it be. */
    private val refreshComicBookCollectionUseCase: RefreshComicBookCollectionUseCase? = null,
) : ViewModel() {

    private val transient = MutableStateFlow(Transient(isLoading = true))
    private val searchText = MutableStateFlow("")

    /** The search text, with the aliases it searches by. */
    private val searchWithAliases: Flow<Pair<String, StoryArcAliases>> = combine(searchText, arcAliases) { text, aliases -> text to aliases }
    private data class Transient(
        val isLoading: Boolean = false,
        val message: UiMessage? = null,
    )

    /** The parts of [syncState] the shelves use, so a long outbox draining doesn't redraw them for every change sent. */
    private data class LibrarySync(
        val isServerReachable: Boolean,
        val lastSyncedAtEpochMillis: Long?,
    )

    /** The containers with their comics counted, and which of them are still syncing. */
    private data class Contents(
        val entries: List<ComicBookCollectionEntry>,
        val containers: List<Container>,
        val syncingIds: Set<ContainerId>,
        /** When the server counted containers the library hasn't caught up with; null when it has. */
        val aheadSinceEpochMillis: Long?,
    )

    private val contents: Flow<Contents> = combine(
        containersRepository.observeContainers(),
        observeComicBookCollectionEntries,
        syncState.map { LibrarySync(it.isServerReachable, it.lastSyncedAtEpochMillis) }.distinctUntilChanged(),
        ::contentsOf,
    )

    val state: StateFlow<ContainerState> =
        combine(
            contents,
            containersRepository.observeContainerSlotMap(),
            transient,
            searchWithAliases,
        ) { contents, rawSlotMap, t, (text, aliases) ->
            val updatedList = contents.containers
            val known = updatedList.map { it.id.value }.toSet()

            val domainSlotMap = rawSlotMap.map { id -> id?.takeIf { it in known }?.let { ContainerId(it) } }
            val inMap = domainSlotMap.filterNotNull().toSet()
            val missing = updatedList.map { it.id }.filter { it !in inMap }
            val finalSlotMap = domainSlotMap + missing.map { it as ContainerId? }
            val containersById = updatedList.associateBy { it.id }

            ContainerState(
                containers = updatedList,
                slotMap = finalSlotMap,
                containersById = containersById,
                syncingContainerIds = contents.syncingIds,
                isLoading = t.isLoading,
                message = t.message,
                search = searchStateFor(text, contents.entries, aliases),
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ContainerState(isLoading = true))

    fun refresh() {
        viewModelScope.launch {
            transient.update { it.copy(isLoading = true) }
            containersRepository.refreshContainers()
            transient.update { it.copy(isLoading = false) }
        }
    }

    init {
        refresh()
        // Containers come in one quick request, so they can be ahead of the library, say after another device filed a
        // box of comics. Fetch the library then, once for each newer set of containers (FIX-102).
        viewModelScope.launch {
            contents.map { it.aheadSinceEpochMillis }.distinctUntilChanged().collectLatest { aheadSince ->
                val refreshLibrary = refreshComicBookCollectionUseCase
                if (aheadSince == null || refreshLibrary == null) return@collectLatest
                // A sync already under way brings the comics; its success ends this wait by catching the library up.
                syncState.first { !it.isSyncing }
                // On its own, so catching up part way through doesn't cancel it.
                viewModelScope.launch { refreshLibrary() }
            }
        }
    }

    /**
     * [containers] in shelf order, counted from the comics on this device, scans still queued here included. Where the
     * library hasn't caught up with a container, the server's count stands in if it's higher, rather than showing a
     * box of comics as empty (FIX-102).
     */
    private fun contentsOf(
        containers: List<Container>,
        entries: List<ComicBookCollectionEntry>,
        sync: LibrarySync,
    ): Contents {
        val entriesByContainer = entries.groupBy { it.containerId }
        val ahead = mutableListOf<Container>()
        val syncingIds = mutableSetOf<ContainerId>()
        val counted = containers
            .sortedWith(compareBy({ it.sortOrder }, { it.createdAtEpochMillis }))
            .map { container ->
                val here = entriesByContainer[container.id].orEmpty()
                val queued = here.count { it.isQueuedOnDevice }
                val isAhead = container.isAheadOfLibrary(syncedComics = here.size - queued, sync.lastSyncedAtEpochMillis)
                if (isAhead) ahead += container
                // Away from home, queued scans are saved offline rather than syncing.
                if (isAhead || (queued > 0 && sync.isServerReachable)) syncingIds += container.id
                container.copy(entryCount = if (isAhead) maxOf(here.size, container.entryCount) else here.size)
            }
        return Contents(entries, counted, syncingIds, ahead.mapNotNull { it.countedAtEpochMillis }.maxOrNull())
    }

    fun createContainer(
        name: String,
        kind: ContainerKind,
    ) {
        viewModelScope.launch {
            transient.update { it.copy(isLoading = true) }
            val result = createContainerUseCase(name, kind)
            transient.update { it.copy(isLoading = false, message = (result as? Result.Failure)?.error?.toUiMessage()) }
        }
    }

    fun renameContainer(
        id: ContainerId,
        newName: String,
    ) {
        viewModelScope.launch {
            val result = renameContainerUseCase(id, newName)
            if (result is Result.Failure) transient.update { it.copy(message = result.error.toUiMessage()) }
        }
    }

    fun deleteContainer(id: ContainerId) {
        viewModelScope.launch {
            val result = deleteContainerUseCase(id)
            if (result is Result.Failure) transient.update { it.copy(message = result.error.toUiMessage()) }
        }
    }

    fun moveContainerToSlot(
        id: ContainerId,
        targetSlot: Int,
    ) {
        val current = state.value.slotMap
        val sourceSlot = current.indexOfFirst { it == id }
        if (sourceSlot < 0 || sourceSlot == targetSlot) return
        val mutable = current.toMutableList()
        while (mutable.size <= targetSlot) mutable.add(null)
        val displaced = mutable[targetSlot]
        mutable[targetSlot] = id
        if (sourceSlot < mutable.size) mutable[sourceSlot] = displaced
        viewModelScope.launch { arrangeShelvesUseCase(mutable.map { it?.value }) }
    }

    fun updateLabel(
        id: ContainerId,
        label: ContainerLabel?,
    ) {
        viewModelScope.launch {
            val result = labelContainerUseCase(id, label)
            if (result is Result.Failure) transient.update { it.copy(message = result.error.toUiMessage()) }
        }
    }

    fun dismissMessage() = transient.update { it.copy(message = null) }

    /** The shelves' search bar changed (FEAT-35); a scan from the shelves sets it to "barcode = …". */
    fun setSearch(text: String) {
        searchText.value = text
    }

    /** The search text right now, read synchronously, for the search bar to start from when the shelves open. */
    val currentSearchText: String get() = searchText.value

    fun searchForBarcode(
        mainCode: String,
        addOn: String?,
    ) = setSearch("barcode = $mainCode${addOn.orEmpty()}")

    private fun searchStateFor(
        text: String,
        entries: List<ComicBookCollectionEntry>,
        aliases: StoryArcAliases,
    ): SearchState {
        if (text.isBlank()) return SearchState(text = text, suggestions = CollectionSearch.suggest(text, entries, aliases))
        val query = CollectionSearch.parse(text)
        return SearchState(
            text = text,
            suggestions = CollectionSearch.suggest(text, entries, aliases),
            result = CollectionSearch.search(entries, query, aliases),
            problem = query.problem,
        )
    }
}
