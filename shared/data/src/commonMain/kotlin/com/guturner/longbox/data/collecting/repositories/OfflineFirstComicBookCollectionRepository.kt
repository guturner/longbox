package com.guturner.longbox.data.collecting.repositories

import com.guturner.longbox.contract.collecting.dtos.CollectionResponse
import com.guturner.longbox.contract.collecting.mappers.ComicBookCollectionEntryMapper
import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.crediting.dtos.ComicBookCreatorDto
import com.guturner.longbox.contract.scanning.dtos.ScanRequest
import com.guturner.longbox.contract.sorting.dtos.StoryArcDto
import com.guturner.longbox.data.collecting.entities.CachedComicBookCollection
import com.guturner.longbox.data.collecting.entities.storyArcKey
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.constants.LocalStoreKeys
import com.guturner.longbox.data.common.stores.KeyValueStore
import com.guturner.longbox.data.session.entities.PendingChange
import com.guturner.longbox.data.session.entities.PendingChangeOutbox
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.logging.entities.AppLogger
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.scanning.repositories.ComicBookScanRepository
import com.guturner.longbox.domain.session.entities.SyncState
import com.guturner.longbox.domain.session.repositories.SyncRepository
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.takeFrom
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Offline-first collection (outbox pattern on the device):
 *  - Reads come from the last synced comic book collection cache merged with queued local changes, so the
 *    comic book collection and "do I own this?" work with no connection.
 *  - Writes go to a durable outbox first and are replayed, in order, whenever the home server
 *    (and its database) is reachable. Each queued scan carries a client id, so replays are idempotent.
 *  - After the outbox drains, the cache is replaced by the server's copy ("cache bust").
 */
@OptIn(ExperimentalUuidApi::class)
class OfflineFirstComicBookCollectionRepository(
    private val apiClient: LongboxApiClient,
    private val store: KeyValueStore,
    private val scope: CoroutineScope,
    private val nowMillis: () -> Long,
) : ComicBookCollectionRepository,
    ComicBookScanRepository,
    SyncRepository {

    private val json = apiClient.json
    private val comicBookCollectionCache = MutableStateFlow<CachedComicBookCollection?>(null)
    private val pendingChangeOutbox = MutableStateFlow(PendingChangeOutbox())
    private val serverSyncState = MutableStateFlow(
        SyncState(
            isServerReachable = false,
            pendingChanges = 0,
            lastSyncedAtEpochMillis = null,
        ),
    )
    private val serverSyncMutex = Mutex()
    private val pendingChangeOutboxMutex = Mutex()
    private val loaded = CompletableDeferred<Unit>()

    override val state: StateFlow<SyncState> = serverSyncState.asStateFlow()

    init {
        scope.launch {
            comicBookCollectionCache.value = store.read(LocalStoreKeys.COMIC_BOOK_COLLECTION)?.let {
                runCatching {
                    json.decodeFromString(CachedComicBookCollection.serializer(), it)
                }.getOrNull()
            }

            pendingChangeOutbox.value = store.read(LocalStoreKeys.OUTBOX)?.let {
                runCatching {
                    json.decodeFromString(PendingChangeOutbox.serializer(), it)
                }.getOrNull()
            } ?: PendingChangeOutbox()

            serverSyncState.update {
                it.copy(
                    pendingChanges = pendingChangeOutbox.value.changes.size,
                    lastSyncedAtEpochMillis = comicBookCollectionCache.value?.syncedAtEpochMillis,
                )
            }

            loaded.complete(Unit)

            syncNow()

            // While roaming, keep probing for home quietly; once there, the outbox drains on its own.
            // When there are server-side PENDING entries (awaiting Metron resolution), poll at a
            // shorter interval so the UI updates within seconds of ScanWorker resolving a scan.
            while (true) {
                val hasPending = comicBookCollectionCache.value?.entries?.any { it.state == "PENDING" } == true

                delay(
                    when {
                        !serverSyncState.value.isServerReachable -> OFFLINE_PROBE_INTERVAL_MS
                        hasPending || pendingChangeOutbox.value.changes.isNotEmpty() -> PENDING_POLL_INTERVAL_MS
                        else -> ONLINE_INTERVAL_MS
                    },
                )

                if (!serverSyncState.value.isServerReachable || pendingChangeOutbox.value.changes.isNotEmpty() || hasPending) {
                    syncNow()
                }
            }
        }
    }

    override fun observeComicBookCollectionEntries(): Flow<List<ComicBookCollectionEntry>> = flow {
        // Nothing until the device's copy is read, so "not loaded yet" is never mistaken for an empty collection:
        // the status bar's Remove All (FEAT-39) can run in a process just started for it.
        loaded.await()
        emitAll(combine(comicBookCollectionCache, pendingChangeOutbox) { cached, queued -> merge(cached, queued) })
    }

    override suspend fun refreshComicBookCollection(): Result<Unit> = syncNow()

    override suspend fun queueComicBookScan(
        barcode: ComicBookBarcode,
        targetContainerId: ContainerId?,
    ): Result<ComicBookCollectionEntry> {
        loaded.await()

        AppLogger.info("Scan", "Queuing scan: ${barcode.fullBarcode}${targetContainerId?.let { " → container ${it.value}" } ?: ""}")

        if (barcode.supplement != null) {
            // A 17-digit scan supersedes any earlier 12-digit-only scan of the same barcode.
            // Drop the stale outbox entry so it isn't replayed to the server. Not a 14-digit one (FIX-101): a
            // periodical add-on names only a month, and 12-digit scans of other months' issues are other comics.
            updateOutbox { changes ->
                changes.filterNot { it is PendingChange.QueueComicBookScan && it.barcode == barcode.upc && it.addOn == null }
            }
            // If the 12-digit-only entry already reached the server, queue a deletion for it.
            comicBookCollectionCache.value?.entries
                ?.firstOrNull { it.scannedBarcode == barcode.upc }
                ?.let { stale -> enqueue(PendingChange.RemoveComicBookCollectionEntry(Uuid.random().toString(), nowMillis(), stale.id)) }
        }

        val change = PendingChange.QueueComicBookScan(Uuid.random().toString(), nowMillis(), barcode.upc, barcode.addOn, targetContainerId?.value)
        enqueue(change)

        scope.launch { syncNow() }

        return Result.Success(asLocalEntry(change))
    }

    override suspend fun removeComicBookCollectionEntry(id: ComicBookCollectionEntryId): Result<Unit> {
        loaded.await()

        if (id.value.startsWith(LOCAL_PREFIX)) {
            // Never reached the server: just drop it from the outbox.
            val changeId = id.value.removePrefix(LOCAL_PREFIX)
            updateOutbox { changes -> changes.filterNot { it.id == changeId } }
        } else {
            enqueue(PendingChange.RemoveComicBookCollectionEntry(Uuid.random().toString(), nowMillis(), id.value))
            scope.launch { syncNow() }
        }

        return Result.Success(Unit)
    }

    override suspend fun syncNow(): Result<Unit> = serverSyncMutex.withLock {
        loaded.await()

        serverSyncState.update {
            it.copy(
                isSyncing = true,
            )
        }

        try {
            if (!apiClient.isServerReachable()) {
                serverSyncState.update {
                    it.copy(
                        isServerReachable = false,
                    )
                }

                AppLogger.debug("Sync", "Server unreachable")

                return Result.Failure(ApplicationError.Offline)
            }

            serverSyncState.update {
                it.copy(
                    isServerReachable = true,
                )
            }

            val done = mutableSetOf<String>()

            var stoppedWith: Result.Failure? = null
            for (change in pendingChangeOutbox.value.changes) {
                if (pendingChangeOutbox.value.changes.none { it.id == change.id }) continue // canceled meanwhile

                when (val result = replay(change)) {
                    is Result.Success<*> -> done += change.id

                    is Result.Failure -> when (result.error) {
                        // Permanent: the server will never accept it. Drop it rather than block the queue.
                        is ApplicationError.InvalidBarcode, is ApplicationError.InvalidInput, ApplicationError.NotFound -> {
                            AppLogger.warn("Sync", "Outbox change ${change.id} dropped permanently: ${result.error}")
                            done += change.id
                        }

                        // Transient (connection dropped, signed out, throttled): stop, keep order, retry later.
                        else -> {
                            AppLogger.warn("Sync", "Outbox replay stopped: ${result.error}")
                            stoppedWith = result
                            break
                        }
                    }
                }
            }

            // Fetch before dropping replayed changes, so queued items don't blink out of the comic book collection
            // between "sent" and "server copy cached". Replays are idempotent if this fetch fails.
            val fresh = if (stoppedWith == null) apiClient.get<CollectionResponse> { url.takeFrom("$API_V1/collection") } else null
            if (fresh is Result.Success) {
                AppLogger.info("Sync", "Collection refreshed: ${fresh.value.entries.size} entries")
                val previous = comicBookCollectionCache.value
                persistCache(
                    CachedComicBookCollection(
                        entries = fresh.value.entries,
                        syncedAtEpochMillis = nowMillis(),
                        creators = previous?.creators.orEmpty(),
                        storyArcs = previous?.storyArcs.orEmpty(),
                    ),
                )
            }

            if (fresh is Result.Success) {
                // For QueueComicBookScan changes that targeted a container, only drop from the outbox once
                // the server entry confirms it was filed. If the entry arrived without containerId, keep
                // the change queued so it shows as a local entry in the container-filtered comic book
                // collection until confirmed. A box that filled up meanwhile can't take it, so the
                // server files it in Overflow instead (FIX-72); that counts as filed, or it would be
                // re-sent forever.
                val scannedCodeToContainerId = fresh.value.entries.associate { it.scannedBarcode to it.containerId }
                val confirmed = done.filterTo(mutableSetOf()) { id ->
                    val change = pendingChangeOutbox.value.changes.find { it.id == id }
                    if (change is PendingChange.QueueComicBookScan && change.targetContainerId != null) {
                        val code = change.barcode + (change.addOn ?: "")
                        scannedCodeToContainerId[code] != null
                    } else {
                        true
                    }
                }
                updateOutbox { changes -> changes.filterNot { it.id in confirmed } }
            } else {
                // No fresh copy: drop only completed removals (and hide them in the cache);
                // completed adds stay queued and are safely re-sent next time.
                val removals = pendingChangeOutbox.value.changes.filterIsInstance<PendingChange.RemoveComicBookCollectionEntry>().filter { it.id in done }
                if (removals.isNotEmpty()) {
                    val gone = removals.map { it.entryId }.toSet()
                    comicBookCollectionCache.value?.let { persistCache(it.copy(entries = it.entries.filterNot { e -> e.id in gone })) }
                    updateOutbox { changes -> changes.filterNot { c -> removals.any { it.id == c.id } } }
                }
            }

            stoppedWith?.let { return it }
            if (fresh is Result.Failure) {
                return fresh
            } else {
                Result.Success(Unit)
            }
        } finally {
            serverSyncState.update { it.copy(isSyncing = false) }
        }
    }

    // ---- read-through helpers used by the catalog for offline detail views ----

    internal fun cachedComicDto(id: Long) = comicBookCollectionCache.value?.entries?.firstNotNullOfOrNull { e -> e.comicBook?.takeIf { it.id == id } }
    internal fun cachedCreator(id: Long) = comicBookCollectionCache.value?.creators?.get(id)
    internal fun cachedStoryArc(id: StoryArcId) = comicBookCollectionCache.value?.storyArcs?.get(storyArcKey(id.value, id.sourceName))

    internal suspend fun rememberCreator(dto: ComicBookCreatorDto) =
        comicBookCollectionCache.value?.let { persistCache(it.copy(creators = it.creators + (dto.id to dto))) }

    internal suspend fun rememberArc(dto: StoryArcDto) =
        comicBookCollectionCache.value?.let { persistCache(it.copy(storyArcs = it.storyArcs + (storyArcKey(dto.id, dto.source) to dto))) }

    private suspend fun replay(change: PendingChange): Result<Unit> = when (change) {
        is PendingChange.QueueComicBookScan -> {
            // targetContainerId is included in the request so the server assigns the container
            // atomically — no second round-trip needed, no race between scan and assignment.
            val scanResult = apiClient.send {
                method = HttpMethod.Post
                url.takeFrom("$API_V1/collection/scans")
                contentType(ContentType.Application.Json)
                setBody(
                    ScanRequest(
                        change.barcode,
                        change.addOn,
                        clientMutationId = change.id,
                        scannedAtEpochMillis = change.createdAtEpochMillis,
                        targetContainerId = change.targetContainerId,
                    ),
                )
            }
            if (scanResult is Result.Failure) return scanResult
            Result.Success(Unit)
        }

        is PendingChange.RemoveComicBookCollectionEntry -> apiClient.send {
            method = HttpMethod.Delete
            url.takeFrom("$API_V1/collection/${change.entryId}")
        }.let { result ->
            // Already gone on the server counts as done (DELETE is idempotent).
            if (result is Result.Failure && result.error != ApplicationError.NotFound) result else Result.Success(Unit)
        }

        // Container changes are replayed by OfflineFirstContainerRepository; they don't belong
        // in the collection outbox. Skip them so the when is exhaustive.
        is PendingChange.CreateContainer,
        is PendingChange.MoveToContainer,
        is PendingChange.RemoveFromContainer,
        -> Result.Success(Unit)
    }

    private fun merge(
        cached: CachedComicBookCollection?,
        queued: PendingChangeOutbox,
    ): List<ComicBookCollectionEntry> {
        val removed = queued.changes.filterIsInstance<PendingChange.RemoveComicBookCollectionEntry>().map { it.entryId }.toSet()
        val server = cached?.entries.orEmpty().filter { it.id !in removed }
            .mapNotNull(ComicBookCollectionEntryMapper::asComicBookCollectionEntry).toMutableList()
        val newLocal = mutableListOf<ComicBookCollectionEntry>()
        for (change in queued.changes.filterIsInstance<PendingChange.QueueComicBookScan>()) {
            val code = change.barcode + (change.addOn ?: "")
            val idx = server.indexOfFirst { it.scannedBarcode == code }
            if (idx >= 0) {
                val entry = server[idx]
                server[idx] = if (change.targetContainerId != null && entry.containerId == null) {
                    entry.copy(copyCount = entry.copyCount + 1, containerId = ContainerId(change.targetContainerId))
                } else {
                    entry.copy(copyCount = entry.copyCount + 1)
                }
            } else {
                newLocal += asLocalEntry(change)
            }
        }
        return server + newLocal
    }

    private fun asLocalEntry(change: PendingChange.QueueComicBookScan) = ComicBookCollectionEntry(
        id = ComicBookCollectionEntryId(LOCAL_PREFIX + change.id),
        scannedBarcode = change.barcode + (change.addOn ?: ""),
        state = ComicBookCollectionEntryLifecycleState.PENDING,
        comicBook = null,
        ownedCoverName = null,
        addedAtEpochMillis = change.createdAtEpochMillis,
        isQueuedOnDevice = true,
        containerId = change.targetContainerId?.let { ContainerId(it) },
    )

    private suspend fun enqueue(change: PendingChange) = updateOutbox { it + change }

    private suspend fun updateOutbox(change: (List<PendingChange>) -> List<PendingChange>) = pendingChangeOutboxMutex.withLock {
        val value = PendingChangeOutbox(change(pendingChangeOutbox.value.changes))
        // Persist before publishing, so a crash never loses a scan the UI already showed as added.
        store.write(LocalStoreKeys.OUTBOX, json.encodeToString(PendingChangeOutbox.serializer(), value))
        pendingChangeOutbox.value = value
        serverSyncState.update { it.copy(pendingChanges = value.changes.size) }
    }

    private suspend fun persistCache(value: CachedComicBookCollection) {
        store.write(LocalStoreKeys.COMIC_BOOK_COLLECTION, json.encodeToString(CachedComicBookCollection.serializer(), value))
        comicBookCollectionCache.value = value
        serverSyncState.update { it.copy(lastSyncedAtEpochMillis = value.syncedAtEpochMillis) }
    }

    private companion object {
        const val LOCAL_PREFIX = "local-"
        const val OFFLINE_PROBE_INTERVAL_MS = 30_000L
        const val PENDING_POLL_INTERVAL_MS = 10_000L
        const val ONLINE_INTERVAL_MS = 60_000L
    }
}
