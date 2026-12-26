package com.guturner.longbox.presentation.collecting.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.usecases.RefreshComicBookCollectionUseCase
import com.guturner.longbox.domain.collecting.usecases.RemoveComicBookFromCollectionUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.CharacterId
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.session.repositories.SyncRepository
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSort
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.BoxContents
import com.guturner.longbox.domain.sorting.entities.BoxItem
import com.guturner.longbox.domain.sorting.entities.CollectionSearch
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionQuery
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionQueryFilter
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.ComicBookDivider
import com.guturner.longbox.domain.sorting.entities.ComicBookDividerDraft
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.entities.StoryArcAliases
import com.guturner.longbox.domain.sorting.entities.StoryArcKey
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository
import com.guturner.longbox.domain.sorting.results.ContainerRoom
import com.guturner.longbox.domain.sorting.usecases.CheckContainerRoomUseCase
import com.guturner.longbox.domain.sorting.usecases.CreateContainerUseCase
import com.guturner.longbox.domain.sorting.usecases.MoveComicBookDividerUseCase
import com.guturner.longbox.domain.sorting.usecases.MoveComicBooksToContainerUseCase
import com.guturner.longbox.domain.sorting.usecases.RemoveComicBookDividerUseCase
import com.guturner.longbox.domain.sorting.usecases.SaveComicBookDividerUseCase
import com.guturner.longbox.domain.sorting.usecases.SortContainerUseCase
import com.guturner.longbox.domain.sorting.usecases.SortLibraryUseCase
import com.guturner.longbox.domain.sorting.usecases.TakeComicBookOutOfContainerUseCase
import com.guturner.longbox.domain.sorting.usecases.ViewComicBookCollectionUseCase
import com.guturner.longbox.presentation.collecting.states.ComicBookCollectionState
import com.guturner.longbox.presentation.common.UiMessage
import com.guturner.longbox.presentation.common.toUiMessage
import com.guturner.longbox.presentation.sorting.states.CollectionTimeline
import com.guturner.longbox.presentation.sorting.states.SearchState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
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
    /** Refuses moves into a box that's full or would overflow (FIX-72); null skips the check. */
    private val checkContainerRoomUseCase: CheckContainerRoomUseCase? = null,
    /** The user's arc aliases, to sort and search the comics by (FEAT-46). */
    arcAliases: Flow<StoryArcAliases> = flowOf(StoryArcAliases.NONE),
    /** Adds and changes the dividers in a box (FEAT-47); null leaves dividers out. */
    private val saveComicBookDividerUseCase: SaveComicBookDividerUseCase? = null,
    /** Changes to the containers go through use cases; [containerRepository] is only read. Null where it's null. */
    private val moveComicBooksToContainerUseCase: MoveComicBooksToContainerUseCase? = null,
    private val createContainerUseCase: CreateContainerUseCase? = containerRepository?.let(::CreateContainerUseCase),
    private val takeComicBookOutOfContainerUseCase: TakeComicBookOutOfContainerUseCase? = containerRepository?.let(::TakeComicBookOutOfContainerUseCase),
    private val sortLibraryUseCase: SortLibraryUseCase? = containerRepository?.let(::SortLibraryUseCase),
    private val sortContainerUseCase: SortContainerUseCase? = containerRepository?.let(::SortContainerUseCase),
    private val moveComicBookDividerUseCase: MoveComicBookDividerUseCase? = containerRepository?.let(::MoveComicBookDividerUseCase),
    private val removeComicBookDividerUseCase: RemoveComicBookDividerUseCase? = containerRepository?.let(::RemoveComicBookDividerUseCase),
) : ViewModel() {

    private val query = MutableStateFlow(ComicBookCollectionQuery())
    private val transient = MutableStateFlow(Transient())

    /** The library's sort with no containers to save it with: kept on this device for this visit. */
    private val selectedUserSort = MutableStateFlow(ComicBookCollectionSortSpec())

    /** The library's sort while not viewing one container: the account's, the same on every device (FIX-99). */
    private val librarySort: Flow<ComicBookCollectionSortSpec> = containerRepository?.observeLibrarySort() ?: selectedUserSort

    /** A container's comic order picked here and still being saved; shown until the saved one arrives. */
    private val unsavedContainerSort = MutableStateFlow<Pair<ContainerId, ComicBookCollectionSortSpec>?>(null)

    /**
     * The order the comics show in. Viewing one container, it's that container's own order, saved
     * for the account so every device shows the same (FIX-64); otherwise the library's, saved the same way (FIX-99).
     */
    private val userSort: Flow<ComicBookCollectionSortSpec?> = combine(
        query,
        librarySort,
        containerRepository?.observeContainers() ?: flowOf(emptyList()),
        unsavedContainerSort,
    ) { q, library, containers, unsaved ->
        val containerId = containerWithOwnOrder(q) ?: return@combine library.takeIf { it.levels.isNotEmpty() }
        val sort = unsaved?.takeIf { it.first == containerId }?.second ?: containers.firstOrNull { it.id == containerId }?.entrySort
        sort?.takeIf { it.levels.isNotEmpty() }
    }

    private data class Transient(
        val isRefreshing: Boolean = false,
        val message: UiMessage? = null,
        val selectedEntries: List<ComicBookCollectionEntryId> = emptyList(),
        val pendingMoves: Map<ComicBookCollectionEntryId, ContainerId> = emptyMap(),
        /** Dividers dropped in a new place and still being saved; shown there until the saved box arrives. */
        val pendingDividerMoves: Map<ComicBookDividerId, Int> = emptyMap(),
    )

    /**
     * The box whose dividers show (FEAT-47): one box in view, whole. Their positions count everything in the box, so
     * they're left out while a search or another filter shows only some of its comics. Null otherwise.
     */
    private val boxInView: Flow<Container?> = combine(query, containerRepository?.observeContainers() ?: flowOf(emptyList())) { q, containers ->
        val containerId = containerWithOwnOrder(q) ?: return@combine null
        val wholeBox = q.filter.text.isBlank() && q.filter.copy(text = "") == ComicBookCollectionQueryFilter(containerIds = setOf(containerId))
        containers.firstOrNull { it.id == containerId }?.takeIf { wholeBox && saveComicBookDividerUseCase != null && it.kind != ContainerKind.STACK }
    }

    /**
     * The query without its search text. The text is searched with the shelves' query language below (FIX-78), not
     * the domain filter's substring match, and typing doesn't need the library filtered again by the rest.
     */
    private val withoutSearchText: Flow<ComicBookCollectionQuery> =
        query.map { it.copy(filter = it.filter.copy(text = "")) }.distinctUntilChanged()

    /** The order to show the comics in, with the aliases it may sort by, and the box whose dividers show. */
    private data class Arrangement(
        val sort: ComicBookCollectionSortSpec?,
        val aliases: StoryArcAliases,
        val box: Container?,
    )

    private val arrangement: Flow<Arrangement> = combine(userSort, arcAliases, boxInView, ::Arrangement)

    val state: StateFlow<ComicBookCollectionState> =
        combine(viewComicBookCollectionUseCase(withoutSearchText), query, transient, syncRepository.state, arrangement) { view, q, t, syncState, arranged ->
            val (sort, aliases, box) = arranged
            val inScope = sort?.comparator(aliases)?.let { view.entries.sortedWith(it) } ?: view.entries
            val search = CollectionSearch.parse(q.filter.text)
            val entries = if (search.isEmpty) inScope else inScope.filter { CollectionSearch.matches(it, search, aliases) }
            ComicBookCollectionState(
                comicBookCollectionEntries = entries,
                // Suggestions come from the comics in view before the search, so they only offer what's here.
                search = SearchState(
                    text = q.filter.text,
                    suggestions = CollectionSearch.suggest(q.filter.text, inScope, aliases),
                    problem = search.problem,
                ),
                facets = view.facets,
                query = q,
                totalInCollection = view.totalInCollection,
                pendingCount = entries.count { it.state == ComicBookCollectionEntryLifecycleState.PENDING && !it.isLookupPaused },
                isRefreshing = t.isRefreshing,
                message = t.message,
                sync = syncState,
                userSortSpec = sort,
                selectedEntries = t.selectedEntries,
                pendingMoveEntries = t.pendingMoves.keys,
                box = box,
                boxItems = box?.let { BoxContents.of(entries, dividersShownIn(it, entries.size, t.pendingDividerMoves)) }
                    ?: entries.map { BoxItem.Comic(it) },
                timeline = CollectionTimeline.of(entries, sort, librarySort = q.sort, aliases = aliases),
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ComicBookCollectionState())

    init {
        refresh()
        // Pending scans resolve server-side at the catalog's pace; poll gently until they settle.
        viewModelScope.launch {
            var wasPending = false
            // Only while home: when roaming, the repository's own probe loop handles reconnection.
            state.map { current ->
                current.sync.isServerReachable &&
                    current.comicBookCollectionEntries.any { e ->
                        e.state == ComicBookCollectionEntryLifecycleState.PENDING && !e.isQueuedOnDevice &&
                            !e.isLookupPaused
                    }
            }
                .distinctUntilChanged().collectLatest { hasPending ->
                    // Resolved scans can rename the unnamed containers they're in (FEAT-37): fetch the new names.
                    if (wasPending && !hasPending) containerRepository?.refreshContainers()
                    wasPending = hasPending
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

    /**
     * The search bar changed. Searched like the shelves' search (FIX-78): plain words match anywhere, or clauses such
     * as "writer IS Tom King AND issue >= 10". Kept in the filter so each library screen remembers its own (FIX-74).
     */
    fun setText(text: String) = updateFilter { it.copy(text = text) }
    fun toggleSeries(id: ComicBookSeriesId) = updateFilter { it.copy(seriesIds = it.seriesIds.toggle(id)) }
    fun togglePublisher(id: PublisherId) = updateFilter { it.copy(publisherIds = it.publisherIds.toggle(id)) }
    fun toggleWriter(id: ComicBookCreatorId) = updateFilter { it.copy(writerIds = it.writerIds.toggle(id)) }
    fun toggleArtist(id: ComicBookCreatorId) = updateFilter { it.copy(artistIds = it.artistIds.toggle(id)) }
    fun toggleStoryArc(key: StoryArcKey) = updateFilter { it.copy(storyArcs = it.storyArcs.toggle(key)) }
    fun toggleContainer(id: ContainerId) = updateFilter { it.copy(containerIds = it.containerIds.toggle(id)) }
    fun toggleCharacter(id: CharacterId) = updateFilter { it.copy(characters = it.characters.toggle(id)) }

    /** "Clear all" in the filter menu: the filters it lists. The search bar is cleared with its own button. */
    fun clearFilters() = updateFilter { ComicBookCollectionQueryFilter(text = it.text) }
    fun setSort(sort: ComicBookCollectionSort) = query.update { it.copy(sort = sort) }

    /** Deep links from the detail screens ("show everything by this writer in my library"). */
    fun showOnly(filter: ComicBookCollectionQueryFilter) = updateFilter { filter }

    /** The filter showing right now, read synchronously (unlike [state]), so a screen being left can remember it. */
    val currentFilter: ComicBookCollectionQueryFilter get() = query.value.filter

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
            if (refusedForRoom(containerId, listOf(comicBookCollectionEntryId))) return@launch
            val result = move(comicBookCollectionEntryId, containerId)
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
            val created = createContainerUseCase?.invoke(name, kind) ?: return@launch
            if (created is Result.Failure) {
                transient.update { it.copy(message = created.error.toUiMessage()) }
                return@launch
            }
            val moved = move(comicBookCollectionEntryId, (created as Result.Success).value.id)
            if (moved is Result.Failure) {
                transient.update { it.copy(message = moved.error.toUiMessage()) }
            } else {
                containerRepository?.refreshContainers()
                refreshComicBookCollectionUseCase()
            }
        }
    }

    fun removeFromContainer(comicBookCollectionEntryId: ComicBookCollectionEntryId) {
        viewModelScope.launch {
            val result = takeComicBookOutOfContainerUseCase?.invoke(comicBookCollectionEntryId)
            if (result is Result.Failure) {
                transient.update { it.copy(message = result.error.toUiMessage()) }
            } else {
                containerRepository?.refreshContainers()
                refreshComicBookCollectionUseCase()
            }
        }
    }

    /**
     * Orders the comics by [spec] (null for the default order), saved straight away for every device: to the
     * container in view, or else to the whole library (FIX-99). If it can't be saved, the saved order comes back.
     */
    fun applyUserSort(spec: ComicBookCollectionSortSpec?) {
        val containerId = containerWithOwnOrder(query.value)
        val sortLibrary = sortLibraryUseCase
        val sortContainer = sortContainerUseCase
        if (containerRepository == null || sortLibrary == null || sortContainer == null) {
            selectedUserSort.value = spec ?: ComicBookCollectionSortSpec()
            return
        }
        if (containerId == null) {
            viewModelScope.launch {
                val result = sortLibrary(spec ?: ComicBookCollectionSortSpec())
                if (result is Result.Failure) transient.update { it.copy(message = result.error.toUiMessage()) }
            }
            return
        }
        val unsaved = containerId to (spec ?: ComicBookCollectionSortSpec())
        unsavedContainerSort.value = unsaved
        viewModelScope.launch {
            val result = sortContainer(unsaved.first, unsaved.second)
            if (result is Result.Failure) transient.update { it.copy(message = result.error.toUiMessage()) }
            // Saved, it now comes from the container; a newer pick stays until that one is saved.
            unsavedContainerSort.update { if (it == unsaved) null else it }
        }
    }

    /**
     * The container being viewed, when it has an order of its own: viewing exactly one, with
     * containers to save the order to. Otherwise the library's order applies.
     *
     * [box]'s dividers as they show: any still being saved in a new place are there already.
     */
    private fun dividersShownIn(
        box: Container,
        comicCount: Int,
        pending: Map<ComicBookDividerId, Int>,
    ): List<ComicBookDivider> {
        var dividers = box.dividers
        pending.forEach { (id, position) ->
            dividers = BoxContents.fit(dividers.map { if (it.id == id) it.copy(position = position) else it }, comicCount, id)
        }
        return dividers
    }

    private fun containerWithOwnOrder(q: ComicBookCollectionQuery): ContainerId? = q.filter.containerIds.singleOrNull()?.takeIf { containerRepository != null }

    fun dismissMessage() = transient.update { it.copy(message = null) }

    /** Puts a divider in the box in view at [position], in front of what's there now (FEAT-47). */
    fun addDivider(
        draft: ComicBookDividerDraft,
        position: Int,
    ) = changeDividers { box, save -> save(box.id, draft, position, null) }

    /** Saves what a divider in the box in view says and its colour. */
    fun editDivider(
        dividerId: ComicBookDividerId,
        draft: ComicBookDividerDraft,
    ) = changeDividers { box, save -> save(box.id, draft, 0, dividerId) }

    /** Takes a divider out of the box in view. */
    fun removeDivider(dividerId: ComicBookDividerId) = changeDividers { box, _ -> removeComicBookDividerUseCase?.invoke(box.id, dividerId) }

    /** Drops a divider at [position] in the box in view. It shows there at once; if the save fails, it goes back. */
    fun moveDivider(
        dividerId: ComicBookDividerId,
        position: Int,
    ) {
        transient.update { it.copy(pendingDividerMoves = it.pendingDividerMoves + (dividerId to position)) }
        changeDividers(
            done = { transient.update { it.copy(pendingDividerMoves = it.pendingDividerMoves - dividerId) } },
        ) { box, _ -> moveComicBookDividerUseCase?.invoke(box.id, dividerId, position) }
    }

    private fun changeDividers(
        done: () -> Unit = {},
        change: suspend (Container, SaveDivider) -> Result<Container>?,
    ) {
        val box = state.value.box
        val save = saveComicBookDividerUseCase
        if (box == null || save == null) return done()
        viewModelScope.launch {
            val result = change(box) { id, draft, position, dividerId -> save(id, draft, position, dividerId) }
            done()
            if (result is Result.Failure) transient.update { it.copy(message = result.error.toUiMessage()) }
        }
    }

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
     * Takes [ids] out of the selection once an action on them is done (FIX-94), leaving any others picked since. An
     * action can finish after a new selection has been started, and that selection isn't the finished action's to drop.
     */
    fun deselect(ids: Collection<ComicBookCollectionEntryId>) = transient.update { t ->
        t.copy(selectedEntries = t.selectedEntries.filterNot { it in ids })
    }

    /**
     * Immediately marks all selected entries as in-flight (grayed out in UI),
     * moves them as one task, and refreshes containers once it ends.
     * If they won't all fit in a box, none move and the selection stays, to pick another (FIX-72).
     */
    fun moveSelectedTo(containerId: ContainerId) {
        val toMove = transient.value.selectedEntries.toSet()
        if (toMove.isEmpty()) return
        viewModelScope.launch {
            if (refusedForRoom(containerId, toMove)) return@launch
            transient.update { t ->
                t.copy(
                    selectedEntries = emptyList(),
                    pendingMoves = t.pendingMoves + toMove.associateWith { containerId },
                )
            }
            val results = moveComicBooksToContainerUseCase?.invoke(toMove, containerId) { entryId ->
                transient.update { t -> t.copy(pendingMoves = t.pendingMoves - entryId) }
            }.orEmpty()
            // Those the task was stopped before stay where they were (FEAT-52).
            transient.update { t -> t.copy(pendingMoves = t.pendingMoves - toMove) }
            val failures = results.values.filterIsInstance<Result.Failure>()
            if (failures.isNotEmpty()) {
                // The server's own reason when it gave one (e.g. the box filled up on another device).
                val reason = failures.firstNotNullOfOrNull { it.error as? ApplicationError.InvalidInput }
                transient.update { it.copy(message = reason?.toUiMessage() ?: UiMessage("Failed to move some comics")) }
            }
            containerRepository?.refreshContainers()
            refreshComicBookCollectionUseCase()
        }
    }

    /** Null when it wasn't tried, because the task was stopped first (FEAT-52). */
    private suspend fun move(
        entryId: ComicBookCollectionEntryId,
        containerId: ContainerId,
    ): Result<ComicBookCollectionEntry>? = moveComicBooksToContainerUseCase?.invoke(listOf(entryId), containerId)?.get(entryId)

    /** True, with a warning shown, when [entryIds] won't all fit in [containerId]. */
    private suspend fun refusedForRoom(
        containerId: ContainerId,
        entryIds: Collection<ComicBookCollectionEntryId>,
    ): Boolean {
        val room = checkContainerRoomUseCase?.invoke(containerId, movingEntryIds = entryIds)
        if (room !is ContainerRoom.Full) return false
        transient.update { it.copy(message = room.toUiMessage()) }
        return true
    }

    private fun updateFilter(change: (ComicBookCollectionQueryFilter) -> ComicBookCollectionQueryFilter) = query.update { it.copy(filter = change(it.filter)) }

    private fun <T> Set<T>.toggle(item: T): Set<T> = if (item in this) this - item else this + item

    private companion object {
        const val POLL_INTERVAL_MS = 5_000L
    }
}

/** How [ComicBookCollectionViewModel] adds or changes a divider, with or without a [ComicBookDividerId] to change. */
private typealias SaveDivider = suspend (ContainerId, ComicBookDividerDraft, Int, ComicBookDividerId?) -> Result<Container>
