package com.guturner.longbox.data.sorting.repositories

import com.guturner.longbox.contract.collecting.dtos.ComicBookCollectionEntryDto
import com.guturner.longbox.contract.collecting.dtos.ReorderComicBookEntriesRequest
import com.guturner.longbox.contract.collecting.mappers.ComicBookCollectionEntryMapper
import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.sorting.dtos.ContainerDto
import com.guturner.longbox.contract.sorting.dtos.ContainerListResponse
import com.guturner.longbox.contract.sorting.dtos.CreateContainerRequest
import com.guturner.longbox.contract.sorting.dtos.MoveComicBookCollectionEntryToContainerRequest
import com.guturner.longbox.contract.sorting.dtos.RenameContainerRequest
import com.guturner.longbox.contract.sorting.dtos.ReorderContainersRequest
import com.guturner.longbox.contract.sorting.dtos.UpdateContainerLabelRequest
import com.guturner.longbox.contract.sorting.mappers.ContainerMapper
import com.guturner.longbox.data.common.stores.KeyValueStore
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.constants.LocalStoreKeys
import com.guturner.longbox.data.sorting.entities.CachedContainers
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository
import io.ktor.client.call.body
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
 */
class OfflineFirstContainerRepository(
    private val apiClient: LongboxApiClient,
    private val store: KeyValueStore,
    private val scope: CoroutineScope,
    private val nowMillis: () -> Long,
) : ContainerRepository {

    private val json = apiClient.json
    private val cache = MutableStateFlow<CachedContainers?>(null)
    private val cacheMutex = Mutex()
    private val slotMap = MutableStateFlow<List<String?>>(emptyList())

    init {
        scope.launch {
            cache.value = store.read(LocalStoreKeys.CONTAINERS)?.let {
                runCatching {
                    json.decodeFromString(CachedContainers.serializer(), it)
                }.getOrNull()
            }

            val stored = store.read(LocalStoreKeys.SLOT_MAP)?.let {
                runCatching {
                    json.decodeFromString(ListSerializer(String.serializer().nullable), it)
                }.getOrNull()
            }

            if (stored != null) {
                slotMap.value = stored
            } else {
                // First install / migration: build a dense list from cached containers sorted by (sortOrder, id)
                val ids = cache.value?.containers.orEmpty()
                    .sortedWith(compareBy({ it.sortOrder }, { it.id }))
                    .map { it.id }
                slotMap.value = ids
                persistSlotMap()
            }
        }
    }

    override fun observeContainers(): Flow<List<Container>> =
        cache.asStateFlow().map { cached ->
            cached?.containers.orEmpty().mapNotNull(ContainerMapper::asContainer)
        }

    override suspend fun refreshContainers(): Result<Unit> {
        val result = apiClient.get<ContainerListResponse> { url.takeFrom("$API_V1/containers") }
        return when (result) {
            is Result.Success -> {
                persistCache(CachedContainers(result.value.containers, nowMillis()))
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
                val dto = try { result.value.body<ContainerDto>() }
                    catch (e: Exception) {
                        if (e is CancellationException) throw e
                        return Result.Failure(ApplicationError.Unexpected("Unexpected server response"))
                    }

                cacheMutex.withLock {
                    cache.value?.let { persistCache(it.copy(containers = it.containers + dto)) }
                        ?: persistCache(CachedContainers(listOf(dto), nowMillis()))
                    val current = slotMap.value.toMutableList()
                    val firstNull = current.indexOfFirst { it == null }
                    if (firstNull >= 0) current[firstNull] = dto.id else current.add(dto.id)
                    slotMap.value = current
                    persistSlotMap()
                }

                ContainerMapper.asContainer(dto)?.let { Result.Success(it) }
                    ?: Result.Failure(ApplicationError.Unexpected("invalid container kind: ${dto.kind}"))
            }

            is Result.Failure -> result
        }
    }

    override suspend fun renameContainer(id: ContainerId, newName: String): Result<Container> {
        val result = apiClient.send {
            method = HttpMethod.Patch
            url.takeFrom("$API_V1/containers/${id.value}")
            contentType(ContentType.Application.Json)
            setBody(RenameContainerRequest(newName))
        }

        return when (result) {
            is Result.Success -> {
                val dto = try { result.value.body<ContainerDto>() }
                    catch (e: Exception) {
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

    override suspend fun updateContainerLabel(id: ContainerId, label: ContainerLabel?): Result<Container> {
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
                )
            )
        }

        return when (result) {
            is Result.Success -> {
                val dto = try { result.value.body<ContainerDto>() }
                    catch (e: Exception) {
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

    override suspend fun reorderComicBookCollectionEntriesInContainer(containerId: ContainerId, orderedComicBookCollectionEntryIds: List<ComicBookCollectionEntryId>): Result<Unit> {
        val result = apiClient.send {
            method = HttpMethod.Put
            url.takeFrom("$API_V1/containers/${containerId.value}/entries/order")
            contentType(ContentType.Application.Json)
            setBody(ReorderComicBookEntriesRequest(orderedComicBookCollectionEntryIds.map { it.value }))
        }

        return when (result) {
            is Result.Success -> Result.Success(Unit)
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
                cacheMutex.withLock {
                    cache.value?.let { persistCache(it.copy(containers = it.containers.filterNot { c -> c.id == id.value })) }
                    val current = slotMap.value.toMutableList()
                    val slot = current.indexOfFirst { it == id.value }
                    if (slot >= 0) current[slot] = null
                    slotMap.value = current
                    persistSlotMap()
                }
                Result.Success(Unit)
            }

            is Result.Failure -> result
        }
    }

    override suspend fun moveComicBookCollectionEntryToContainer(comicBookCollectionEntryId: ComicBookCollectionEntryId, containerId: ContainerId): Result<ComicBookCollectionEntry> {
        val result = apiClient.send {
            method = HttpMethod.Post
            url.takeFrom("$API_V1/containers/${containerId.value}/entries")
            contentType(ContentType.Application.Json)
            setBody(MoveComicBookCollectionEntryToContainerRequest(comicBookCollectionEntryId.value))
        }

        return when (result) {
            is Result.Success -> {
                val dto = result.value.body<ComicBookCollectionEntryDto>()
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
                        scannedBarcode = "",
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

    override fun observeContainerSlotMap(): Flow<List<String?>> = slotMap.asStateFlow()

    override suspend fun updateContainerSlotMap(map: List<String?>) {
        slotMap.value = map
        persistSlotMap()
    }

    private suspend fun persistSlotMap() {
        store.write(LocalStoreKeys.SLOT_MAP, json.encodeToString(ListSerializer(String.serializer().nullable), slotMap.value))
    }

    private suspend fun persistCache(value: CachedContainers) {
        store.write(LocalStoreKeys.CONTAINERS, json.encodeToString(CachedContainers.serializer(), value))
        cache.value = value
    }
}
