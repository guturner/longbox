package com.guturner.longbox.data.sorting.repositories

import com.guturner.longbox.contract.collecting.dtos.ComicBookCollectionEntryDto
import com.guturner.longbox.contract.collecting.mappers.ComicBookCollectionEntryMapper
import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.sorting.dtos.ContainerDto
import com.guturner.longbox.contract.sorting.dtos.ContainerListResponse
import com.guturner.longbox.contract.sorting.dtos.CreateContainerRequest
import com.guturner.longbox.contract.sorting.dtos.LibrarySortDto
import com.guturner.longbox.contract.sorting.dtos.MoveComicBookCollectionEntryToContainerRequest
import com.guturner.longbox.contract.sorting.dtos.MoveComicBookDividerRequest
import com.guturner.longbox.contract.sorting.dtos.RenameContainerRequest
import com.guturner.longbox.contract.sorting.dtos.ReorderContainersRequest
import com.guturner.longbox.contract.sorting.dtos.UpdateContainerEntrySortRequest
import com.guturner.longbox.contract.sorting.dtos.UpdateContainerLabelRequest
import com.guturner.longbox.contract.sorting.dtos.UpdateContainerLayoutRequest
import com.guturner.longbox.contract.sorting.mappers.ContainerMapper
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.constants.LocalStoreKeys
import com.guturner.longbox.data.common.stores.KeyValueStore
import com.guturner.longbox.data.sorting.entities.CachedContainers
import com.guturner.longbox.data.sorting.entities.PendingShelfLayout
import com.guturner.longbox.data.tasking.entities.ActionAsyncTask
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.AsyncTaskId
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.ComicBookDividerDraft
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.entities.ShelfLayout
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository
import com.guturner.longbox.domain.tasking.constants.AsyncTaskKind
import com.guturner.longbox.domain.tasking.constants.AsyncTaskOutcome
import com.guturner.longbox.domain.tasking.constants.AsyncTaskStatus
import com.guturner.longbox.domain.tasking.entities.AsyncTask
import com.guturner.longbox.domain.tasking.entities.AsyncTaskSummary
import com.guturner.longbox.domain.tasking.repositories.AsyncTaskHistoryRepository
import com.guturner.longbox.domain.tasking.repositories.AsyncTaskRepository
import io.ktor.client.call.body
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.takeFrom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer

/**
 * Offline-first container repository.
 *
 * Container creation is offline-capable; rename, delete, move, and remove-from-container
 * require the server to be reachable (they're low-frequency operations during shelf organization).
 *
 * The shelf layout belongs to the account, not the device: each container's [ContainerDto.sortOrder]
 * is its 1-based shelf slot. Moves show at once and are saved to the server; one made while the
 * server is unreachable is kept as a pending layout and saved on the next refresh.
 *
 * The whole library's order (FIX-99) is the account's too. It comes with the container list and is kept on the
 * device; changing it needs the server, like a box's own order.
 *
 * Saving a layout is a task (FEAT-52): paused, it stays on this device's screen, and newer moves join it.
 */
class OfflineFirstContainerRepository(
    private val apiClient: LongboxApiClient,
    private val store: KeyValueStore,
    private val scope: CoroutineScope,
    private val taskHistory: AsyncTaskHistoryRepository? = null,
    private val nowMillis: () -> Long,
) : ContainerRepository,
    AsyncTaskRepository {

    private val json = apiClient.json
    private val cache = MutableStateFlow<CachedContainers?>(null)
    private val cacheMutex = Mutex()

    /** The whole library's order (FIX-99), as last fetched or chosen. */
    private val librarySort = MutableStateFlow(LibrarySortDto())
    private val librarySortMutex = Mutex()

    /** A layout the server hasn't confirmed yet; it wins over the server's until it's saved. */
    private val unsavedLayout = MutableStateFlow<PendingShelfLayout?>(null)
    private val pendingLayout: PendingShelfLayout? get() = unsavedLayout.value

    private val isLayoutPaused = MutableStateFlow(false)
    private val isSavingLayout = MutableStateFlow(false)

    private val layoutMutex = Mutex()

    private val loaded = scope.launch {
        cache.value = carryOverNarrowerCache(current = readCache(LocalStoreKeys.CONTAINERS))
        store.read(LocalStoreKeys.LIBRARY_SORT)
            ?.let { runCatching { json.decodeFromString(LibrarySortDto.serializer(), it) }.getOrNull() }
            ?.let { librarySort.value = it }
        isLayoutPaused.value = store.read(LocalStoreKeys.SHELF_LAYOUT_PAUSED) != null
        unsavedLayout.value = carryOverNarrowerPendingLayout(current = readPendingLayout(LocalStoreKeys.PENDING_SHELF_LAYOUT))

        // Before layouts synced, each device kept its own under LEGACY_SLOT_MAP. Carry it over
        // once: it's saved only if nobody has arranged the account's shelves yet, so the first
        // device to update keeps its layout and the rest pick that one up.
        store.read(LocalStoreKeys.LEGACY_SLOT_MAP)?.let { legacy ->
            val slots = runCatching {
                json.decodeFromString(ListSerializer(String.serializer().nullable), legacy)
            }.getOrNull()?.let { ShelfLayout.widened(it, from = ShelfLayout.LEGACY_SLOTS_PER_SHELF) }
            if (slots != null && pendingLayout == null) {
                savePendingLayout(PendingShelfLayout(slots, onlyIfUnarranged = true))
                cache.value?.let { persistCache(it.copy(containers = withLayout(it.containers, slots))) }
            }
            store.delete(LocalStoreKeys.LEGACY_SLOT_MAP)
        }
    }

    override fun observeContainers(): Flow<List<Container>> = cache.asStateFlow().map { cached ->
        // With when they were counted, so a count newer than the synced library can be told apart (FIX-102).
        cached?.containers.orEmpty().mapNotNull { dto -> ContainerMapper.asContainer(dto)?.copy(countedAtEpochMillis = cached?.syncedAtEpochMillis) }
    }

    override suspend fun refreshContainers(): Result<Unit> {
        loaded.join()
        val pending = pendingLayout
        if (pending != null && !isLayoutPaused.value) {
            val pushed = pushLayout(pending)
            // Saving it returns the account's containers, so there's nothing left to fetch;
            // and if the server can't be reached, the fetch would fail the same way.
            if (pushed is Result.Success) return pushed
            if (pushed is Result.Failure && pushed.error is ApplicationError.Offline) return pushed
        }

        val result = apiClient.get<ContainerListResponse> { url.takeFrom("$API_V1/containers") }
        return when (result) {
            is Result.Success -> {
                // A server older than FIX-99 sends no library order; keep the one the device has.
                result.value.librarySort?.let { sort -> keepLibrarySort { sort } }
                cacheMutex.withLock {
                    // A layout still waiting to be saved stays on screen rather than snapping back.
                    val containers = pendingLayout?.let { withLayout(result.value.containers, it.slots) } ?: result.value.containers
                    persistCache(CachedContainers(containers, nowMillis()))
                }
                Result.Success(Unit)
            }

            is Result.Failure -> result
        }
    }

    override suspend fun createContainer(
        name: String,
        kind: ContainerKind,
        clientMutationId: String?,
    ): Result<Container> {
        val result = apiClient.send {
            method = HttpMethod.Post
            url.takeFrom("$API_V1/containers")
            contentType(ContentType.Application.Json)
            setBody(CreateContainerRequest(name, kind.name, clientMutationId))
        }

        return when (result) {
            is Result.Success -> {
                val dto = try {
                    result.value.body<ContainerDto>()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    return Result.Failure(ApplicationError.Unexpected("Unexpected server response"))
                }

                // The server put it in the account's first empty shelf slot.
                cacheMutex.withLock {
                    cache.value?.let { persistCache(it.copy(containers = it.containers + dto)) }
                        ?: persistCache(CachedContainers(listOf(dto), nowMillis()))
                }

                ContainerMapper.asContainer(dto)?.let { Result.Success(it) }
                    ?: Result.Failure(ApplicationError.Unexpected("invalid container kind: ${dto.kind}"))
            }

            is Result.Failure -> result
        }
    }

    override suspend fun renameContainer(
        id: ContainerId,
        newName: String,
    ): Result<Container> {
        val result = apiClient.send {
            method = HttpMethod.Patch
            url.takeFrom("$API_V1/containers/${id.value}")
            contentType(ContentType.Application.Json)
            setBody(RenameContainerRequest(newName))
        }

        return when (result) {
            is Result.Success -> {
                val dto = try {
                    result.value.body<ContainerDto>()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    return Result.Failure(ApplicationError.Unexpected("Unexpected server response"))
                }

                cacheMutex.withLock {
                    cache.value?.let { cached ->
                        persistCache(cached.copy(containers = cached.containers.map { if (it.id == id.value) dto else it }))
                    }
                }

                ContainerMapper.asContainer(dto)?.let { Result.Success(it) }
                    ?: Result.Failure(ApplicationError.Unexpected("invalid container kind: ${dto.kind}"))
            }

            is Result.Failure -> result
        }
    }

    override suspend fun updateContainerLabel(
        id: ContainerId,
        label: ContainerLabel?,
    ): Result<Container> {
        val result = apiClient.send {
            method = HttpMethod.Patch
            url.takeFrom("$API_V1/containers/${id.value}/label")
            contentType(ContentType.Application.Json)
            setBody(
                UpdateContainerLabelRequest(
                    logo = label?.logo?.name,
                    text = label?.text?.takeIf { it.isNotEmpty() },
                    textPosition = label?.textPosition?.name,
                    showInQr = label?.showInQr ?: true,
                ),
            )
        }

        return when (result) {
            is Result.Success -> {
                val dto = try {
                    result.value.body<ContainerDto>()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    return Result.Failure(ApplicationError.Unexpected("Unexpected server response"))
                }

                cacheMutex.withLock {
                    cache.value?.let { cached ->
                        persistCache(cached.copy(containers = cached.containers.map { if (it.id == id.value) dto else it }))
                    }
                }

                ContainerMapper.asContainer(dto)?.let { Result.Success(it) }
                    ?: Result.Failure(ApplicationError.Unexpected("invalid container kind: ${dto.kind}"))
            }

            is Result.Failure -> result
        }
    }

    override suspend fun reorderContainers(orderedIds: List<ContainerId>): Result<Unit> {
        // Optimistic local reorder first (immediate UI feedback)
        cacheMutex.withLock {
            cache.value?.let { cached ->
                val indexById = orderedIds.mapIndexed { i, id -> id.value to (i + 1) }.toMap()
                val reordered = cached.containers
                    .sortedBy { indexById[it.id] ?: Int.MAX_VALUE }
                    .map { dto -> indexById[dto.id]?.let { dto.copy(sortOrder = it) } ?: dto }
                persistCache(cached.copy(containers = reordered))
            }
        }

        val result = apiClient.send {
            method = HttpMethod.Put
            url.takeFrom("$API_V1/containers/order")
            contentType(ContentType.Application.Json)
            setBody(ReorderContainersRequest(orderedIds.map { it.value }))
        }

        return when (result) {
            is Result.Success -> Result.Success(Unit)
            is Result.Failure -> result
        }
    }

    override suspend fun updateContainerEntrySort(
        id: ContainerId,
        sort: ComicBookCollectionSortSpec,
    ): Result<Container> {
        val result = apiClient.send {
            method = HttpMethod.Put
            url.takeFrom("$API_V1/containers/${id.value}/entry-sort")
            contentType(ContentType.Application.Json)
            setBody(UpdateContainerEntrySortRequest(ContainerMapper.asEntrySortDtos(sort)))
        }

        return when (result) {
            is Result.Success -> {
                val dto = try {
                    result.value.body<ContainerDto>()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    return Result.Failure(ApplicationError.Unexpected("Unexpected server response"))
                }

                cacheMutex.withLock {
                    cache.value?.let { cached ->
                        persistCache(cached.copy(containers = cached.containers.map { if (it.id == id.value) dto else it }))
                    }
                }

                ContainerMapper.asContainer(dto)?.let { Result.Success(it) }
                    ?: Result.Failure(ApplicationError.Unexpected("invalid container kind: ${dto.kind}"))
            }

            is Result.Failure -> result
        }
    }

    override fun observeLibrarySort(): Flow<ComicBookCollectionSortSpec> = librarySort.map { ContainerMapper.asEntrySort(it.levels) }.distinctUntilChanged()

    override suspend fun updateLibrarySort(sort: ComicBookCollectionSortSpec): Result<Unit> {
        loaded.join()
        val before = librarySort.value
        val chosen = LibrarySortDto(ContainerMapper.asEntrySortDtos(sort))
        // Shows straight away; every device has it once the server does.
        keepLibrarySort { chosen }
        val result = apiClient.send {
            method = HttpMethod.Put
            url.takeFrom("$API_V1/containers/library-sort")
            contentType(ContentType.Application.Json)
            setBody(chosen)
        }
        if (result is Result.Failure) {
            // Put back, unless something else changed it in the meantime.
            keepLibrarySort { current -> if (current == chosen) before else current }
            return result
        }
        return Result.Success(Unit)
    }

    /** Changes the library's order and keeps it on the device. */
    private suspend fun keepLibrarySort(change: (LibrarySortDto) -> LibrarySortDto) = librarySortMutex.withLock {
        loaded.join()
        val changed = change(librarySort.value)
        store.write(LocalStoreKeys.LIBRARY_SORT, json.encodeToString(LibrarySortDto.serializer(), changed))
        librarySort.value = changed
    }

    override suspend fun addDivider(
        id: ContainerId,
        draft: ComicBookDividerDraft,
        position: Int,
    ): Result<Container> = saveDividers(id) {
        method = HttpMethod.Post
        url.takeFrom("$API_V1/containers/${id.value}/dividers")
        contentType(ContentType.Application.Json)
        setBody(ContainerMapper.asSaveComicBookDividerRequest(draft, position))
    }

    override suspend fun updateDivider(
        id: ContainerId,
        dividerId: ComicBookDividerId,
        draft: ComicBookDividerDraft,
    ): Result<Container> = saveDividers(id) {
        method = HttpMethod.Put
        url.takeFrom("$API_V1/containers/${id.value}/dividers/${dividerId.value}")
        contentType(ContentType.Application.Json)
        setBody(ContainerMapper.asSaveComicBookDividerRequest(draft))
    }

    override suspend fun moveDivider(
        id: ContainerId,
        dividerId: ComicBookDividerId,
        position: Int,
    ): Result<Container> = saveDividers(id) {
        method = HttpMethod.Put
        url.takeFrom("$API_V1/containers/${id.value}/dividers/${dividerId.value}/position")
        contentType(ContentType.Application.Json)
        setBody(MoveComicBookDividerRequest(position))
    }

    override suspend fun removeDivider(
        id: ContainerId,
        dividerId: ComicBookDividerId,
    ): Result<Container> = saveDividers(id) {
        method = HttpMethod.Delete
        url.takeFrom("$API_V1/containers/${id.value}/dividers/${dividerId.value}")
    }

    /**
     * Sends a change to box [id]'s dividers (FEAT-47), which needs the server, like moving comics. The server answers
     * the box as it now stands, which replaces the cached copy so the dividers show away from home too.
     */
    private suspend fun saveDividers(
        id: ContainerId,
        request: HttpRequestBuilder.() -> Unit,
    ): Result<Container> {
        val result = apiClient.send(request)
        return when (result) {
            is Result.Success -> {
                val dto = try {
                    result.value.body<ContainerDto>()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    return Result.Failure(ApplicationError.Unexpected("Unexpected server response"))
                }
                cacheMutex.withLock {
                    cache.value?.let { cached ->
                        persistCache(cached.copy(containers = cached.containers.map { if (it.id == id.value) dto else it }))
                    }
                }
                ContainerMapper.asContainer(dto)?.let { Result.Success(it) }
                    ?: Result.Failure(ApplicationError.Unexpected("invalid container kind: ${dto.kind}"))
            }

            is Result.Failure -> result
        }
    }

    override suspend fun deleteContainer(id: ContainerId): Result<Unit> {
        val result = apiClient.send {
            method = HttpMethod.Delete
            url.takeFrom("$API_V1/containers/${id.value}")
        }

        return when (result) {
            is Result.Success -> {
                // Its shelf slot simply becomes empty.
                cacheMutex.withLock {
                    cache.value?.let { persistCache(it.copy(containers = it.containers.filterNot { c -> c.id == id.value })) }
                }
                Result.Success(Unit)
            }

            is Result.Failure -> result
        }
    }

    override suspend fun moveComicBookCollectionEntryToContainer(
        comicBookCollectionEntryId: ComicBookCollectionEntryId,
        containerId: ContainerId,
    ): Result<ComicBookCollectionEntry> {
        val result = apiClient.send {
            method = HttpMethod.Post
            url.takeFrom("$API_V1/containers/${containerId.value}/entries")
            contentType(ContentType.Application.Json)
            setBody(MoveComicBookCollectionEntryToContainerRequest(comicBookCollectionEntryId.value))
        }

        return when (result) {
            is Result.Success -> {
                val dto = try {
                    result.value.body<ComicBookCollectionEntryDto>()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    return Result.Failure(ApplicationError.Unexpected("Unexpected server response"))
                }
                ComicBookCollectionEntryMapper.asComicBookCollectionEntry(dto)?.let { Result.Success(it) }
                    ?: Result.Failure(ApplicationError.Unexpected("invalid entry response"))
            }

            is Result.Failure -> result
        }
    }

    override suspend fun removeComicBookCollectionEntryFromContainer(comicBookCollectionEntryId: ComicBookCollectionEntryId): Result<ComicBookCollectionEntry> {
        // Server route: DELETE /containers/{containerId}/entries/{id}
        // The containerId segment is required by the router but ignored by the service (only entryId matters).
        // We use "_" as a placeholder since we don't track it on the client side.
        val result = apiClient.send {
            method = HttpMethod.Delete
            url.takeFrom("$API_V1/containers/_/entries/${comicBookCollectionEntryId.value}")
        }

        return when (result) {
            is Result.Success -> {
                // 204 No Content: the entry is now unorganised. Build a minimal success entry.
                // The collection repo will serve the full updated entry on the next sync.
                Result.Success(
                    ComicBookCollectionEntry(
                        id = comicBookCollectionEntryId,
                        scannedBarcode = null,
                        state = ComicBookCollectionEntryLifecycleState.IN_STACK,
                        comicBook = null,
                        ownedCoverName = null,
                        addedAtEpochMillis = nowMillis(),
                    ),
                )
            }

            is Result.Failure -> result
        }
    }

    override fun observeContainerSlotMap(): Flow<List<String?>> = cache.asStateFlow().map { cached ->
        // Oldest first, so if two ever claim one slot the same one wins on every device.
        ShelfLayout.grid(cached?.containers.orEmpty().sortedBy { it.createdAtEpochMillis }.map { it.id to it.sortOrder })
    }

    override suspend fun updateContainerSlotMap(map: List<String?>) {
        loaded.join()
        val pending = PendingShelfLayout(map, onlyIfUnarranged = false)
        cacheMutex.withLock {
            savePendingLayout(pending)
            cache.value?.let { persistCache(it.copy(containers = withLayout(it.containers, map))) }
        }
        val pushed = pushLayout(pending)
        // Never going to be accepted: put the shelves back the way the server has them.
        if ((pushed as? Result.Failure)?.error is ApplicationError.InvalidInput) refreshContainers()
    }

    /**
     * Saves [pending] to the server and caches the account's containers it returns. On failure the
     * layout stays pending for the next refresh, unless the server will never accept it.
     */
    private suspend fun pushLayout(pending: PendingShelfLayout): Result<Unit> = layoutMutex.withLock {
        // One save at a time, in order, so an older layout can never land after a newer one.
        // A layout a newer move has already replaced needn't be sent at all.
        if (pendingLayout != pending || isLayoutPaused.value) return@withLock Result.Success(Unit)

        isSavingLayout.value = true
        val result = try {
            apiClient.send {
                method = HttpMethod.Put
                url.takeFrom("$API_V1/containers/layout")
                contentType(ContentType.Application.Json)
                setBody(UpdateContainerLayoutRequest(pending.slots, pending.onlyIfUnarranged))
            }
        } finally {
            isSavingLayout.value = false
        }

        when (result) {
            is Result.Success -> {
                val saved = try {
                    result.value.body<ContainerListResponse>()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    return@withLock Result.Failure(ApplicationError.Unexpected("Unexpected server response"))
                }
                cacheMutex.withLock {
                    // A newer move may have replaced this layout while the request was out; leave
                    // that one pending (and on screen) for its own request.
                    if (pendingLayout == pending) {
                        clearPendingLayout()
                        persistCache(CachedContainers(saved.containers, nowMillis()))
                    }
                }
                taskHistory?.recordFinishedTask(layoutSummary(), AsyncTaskOutcome.DONE)
                Result.Success(Unit)
            }

            is Result.Failure -> {
                if (result.error is ApplicationError.InvalidInput) {
                    cacheMutex.withLock { if (pendingLayout == pending) clearPendingLayout() }
                    taskHistory?.recordFinishedTask(layoutSummary(), AsyncTaskOutcome.FAILED)
                }
                result
            }
        }
    }

    override fun observeTasks(): Flow<List<AsyncTask>> = combine(unsavedLayout, isLayoutPaused, isSavingLayout) { layout, paused, saving ->
        if (layout == null && !paused) emptyList() else listOf(layoutTask(paused, saving))
    }

    private fun layoutTask(
        paused: Boolean,
        saving: Boolean,
    ) = ActionAsyncTask(
        layoutSummary().copy(
            status = when {
                paused -> AsyncTaskStatus.PAUSED
                saving -> AsyncTaskStatus.RUNNING
                else -> AsyncTaskStatus.WAITING
            },
        ),
        onPause = { savePaused(true) },
        onResume = {
            savePaused(false)
            scope.launch { refreshContainers() }
            Result.Success(Unit)
        },
        onStop = ::discardLayout,
    )

    /** Forgets a layout not saved yet; the shelves go back to the server's once they can be fetched. */
    private suspend fun discardLayout(): Result<Unit> {
        // Behind a save already out, which is the server's by then.
        layoutMutex.withLock {
            cacheMutex.withLock {
                if (pendingLayout != null) {
                    clearPendingLayout()
                    taskHistory?.recordFinishedTask(layoutSummary(), AsyncTaskOutcome.STOPPED)
                }
            }
        }
        savePaused(false)
        scope.launch { refreshContainers() }
        return Result.Success(Unit)
    }

    private suspend fun savePaused(value: Boolean): Result<Unit> {
        if (value) store.write(LocalStoreKeys.SHELF_LAYOUT_PAUSED, "true") else store.delete(LocalStoreKeys.SHELF_LAYOUT_PAUSED)
        isLayoutPaused.value = value
        return Result.Success(Unit)
    }

    private fun layoutSummary() = AsyncTaskSummary(LAYOUT_TASK_ID, AsyncTaskKind.SAVE_SHELF_LAYOUT)

    /** [containers] with the slots [layout] gives them, placed the way the server will place them. */
    private fun withLayout(
        containers: List<ContainerDto>,
        layout: List<String?>,
    ): List<ContainerDto> {
        val current = containers.sortedBy { it.createdAtEpochMillis }.map { it.id to it.sortOrder }
        val slots = ShelfLayout.assign(current, layout)
        return containers.map { dto -> slots[dto.id]?.let { dto.copy(sortOrder = it) } ?: dto }
    }

    private suspend fun readCache(key: String): CachedContainers? = store.read(key)?.let {
        runCatching { json.decodeFromString(CachedContainers.serializer(), it) }.getOrNull()
    }

    private suspend fun readPendingLayout(key: String): PendingShelfLayout? = store.read(key)?.let {
        runCatching { json.decodeFromString(PendingShelfLayout.serializer(), it) }.getOrNull()
    }

    /**
     * [current], or else the containers cached when shelves were narrower, on the same shelves now they hold 12: 6 before
     * FEAT-50, 3 before FEAT-34. The newest one wins, and every narrower one is deleted, read or not.
     */
    private suspend fun carryOverNarrowerCache(current: CachedContainers?): CachedContainers? {
        val widened = current ?: NARROWER_CACHES.firstNotNullOfOrNull { (key, slotsPerShelf) ->
            readCache(key)?.let { cached ->
                cached.copy(containers = cached.containers.map { it.copy(sortOrder = ShelfLayout.widenedSlot(it.sortOrder, slotsPerShelf)) })
            }
        }?.also { persistCache(it) }
        NARROWER_CACHES.forEach { (key, _) -> store.delete(key) }
        return widened
    }

    /** [current], or else a move saved here, but not yet on the server, when shelves were narrower; widened the same way. */
    private suspend fun carryOverNarrowerPendingLayout(current: PendingShelfLayout?): PendingShelfLayout? {
        val widened = current ?: NARROWER_PENDING_LAYOUTS.firstNotNullOfOrNull { (key, slotsPerShelf) ->
            readPendingLayout(key)?.let { it.copy(slots = ShelfLayout.widened(it.slots, slotsPerShelf)) }
        }?.also { savePendingLayout(it) }
        NARROWER_PENDING_LAYOUTS.forEach { (key, _) -> store.delete(key) }
        return widened
    }

    private suspend fun savePendingLayout(value: PendingShelfLayout) {
        store.write(LocalStoreKeys.PENDING_SHELF_LAYOUT, json.encodeToString(PendingShelfLayout.serializer(), value))
        unsavedLayout.value = value
    }

    private suspend fun clearPendingLayout() {
        store.delete(LocalStoreKeys.PENDING_SHELF_LAYOUT)
        unsavedLayout.value = null
    }

    private suspend fun persistCache(value: CachedContainers) {
        store.write(LocalStoreKeys.CONTAINERS, json.encodeToString(CachedContainers.serializer(), value))
        cache.value = value
    }

    private companion object {
        val LAYOUT_TASK_ID = AsyncTaskId("save-shelf-layout")

        /** Where containers were cached when shelves were narrower, newest first, with how many fit on a shelf then. */
        val NARROWER_CACHES = listOf(
            LocalStoreKeys.SIX_SLOT_CONTAINERS to ShelfLayout.SIX_SLOTS_PER_SHELF,
            LocalStoreKeys.LEGACY_CONTAINERS to ShelfLayout.LEGACY_SLOTS_PER_SHELF,
        )

        /** Where unsaved moves were kept when shelves were narrower, newest first, with how many fit on a shelf then. */
        val NARROWER_PENDING_LAYOUTS = listOf(
            LocalStoreKeys.SIX_SLOT_PENDING_SHELF_LAYOUT to ShelfLayout.SIX_SLOTS_PER_SHELF,
            LocalStoreKeys.LEGACY_PENDING_SHELF_LAYOUT to ShelfLayout.LEGACY_SLOTS_PER_SHELF,
        )
    }
}
