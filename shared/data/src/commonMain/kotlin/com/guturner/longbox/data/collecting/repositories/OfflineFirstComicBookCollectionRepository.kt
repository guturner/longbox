package com.guturner.longbox.data.collecting.repositories

import com.guturner.longbox.contract.collecting.dtos.CollectionResponse
import com.guturner.longbox.contract.collecting.dtos.ComicBookCollectionEntryDto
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
import com.guturner.longbox.data.tasking.entities.ActionAsyncTask
import com.guturner.longbox.domain.collecting.constants.CatalogLookupAction
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.AsyncTaskId
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.logging.entities.AppLogger
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.scanning.repositories.ComicBookScanRepository
import com.guturner.longbox.domain.session.entities.SyncState
import com.guturner.longbox.domain.session.repositories.SyncRepository
import com.guturner.longbox.domain.tasking.constants.AsyncTaskKind
import com.guturner.longbox.domain.tasking.constants.AsyncTaskOutcome
import com.guturner.longbox.domain.tasking.constants.AsyncTaskStatus
import com.guturner.longbox.domain.tasking.entities.AsyncTask
import com.guturner.longbox.domain.tasking.entities.AsyncTaskProgress
import com.guturner.longbox.domain.tasking.entities.AsyncTaskSummary
import com.guturner.longbox.domain.tasking.repositories.AsyncTaskHistoryRepository
import com.guturner.longbox.domain.tasking.repositories.AsyncTaskRepository
import io.ktor.client.call.body
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.takeFrom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Offline-first collection (outbox pattern on the device):
 *  - Reads come from the last synced comic book collection cache merged with queued local changes, so the
 *    comic book collection and "do I own this?" work with no connection.
 *  - Writes go to a durable outbox first and are replayed, in order, whenever the home server
 *    (and its database) is reachable. Each queued scan carries a client id, so replays are idempotent.
 *  - After the outbox drains, the cache is replaced by the server's copy ("cache bust").
 *
 * Its tasks (FEAT-52) are the sync itself, each change in the outbox, and each scan the server is still looking up.
 */
@OptIn(ExperimentalUuidApi::class)
class OfflineFirstComicBookCollectionRepository(
    private val apiClient: LongboxApiClient,
    private val store: KeyValueStore,
    private val scope: CoroutineScope,
    private val taskHistory: AsyncTaskHistoryRepository? = null,
    private val nowMillis: () -> Long,
) : ComicBookCollectionRepository,
    ComicBookScanRepository,
    SyncRepository,
    AsyncTaskRepository {

    /** How far a sync is through the outbox (FEAT-52). */
    private data class OutboxRun(
        val sendingId: String? = null,
        /** Changes the server has, or may have, but hasn't confirmed: too late to stop. */
        val sentIds: Set<String> = emptySet(),
        val progress: AsyncTaskProgress? = null,
    )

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
    private val outboxRun = MutableStateFlow(OutboxRun())

    /** The sync under way, to stop it. */
    private var currentSync: Job? = null

    /** Counts stops, so a sync asked for before one doesn't start after it. */
    private val syncStops = MutableStateFlow(0)

    /** The user stopped a sync: none starts by itself until something asks for one. */
    private var isAutoSyncHeld = false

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
                it.withOutbox(pendingChangeOutbox.value).copy(lastSyncedAtEpochMillis = comicBookCollectionCache.value?.syncedAtEpochMillis)
            }

            loaded.complete(Unit)

            syncNow()

            // While roaming, keep probing for home quietly; once there, the outbox drains on its own.
            // When there are server-side PENDING entries (awaiting Metron resolution), poll at a
            // shorter interval so the UI updates within seconds of ScanWorker resolving a scan.
            while (true) {
                val hasPending = comicBookCollectionCache.value?.entries?.any { it.state == PENDING && !it.lookupPaused } == true

                delay(
                    when {
                        !serverSyncState.value.isServerReachable -> OFFLINE_PROBE_INTERVAL_MS
                        hasPending || pendingChangeOutbox.value.sendable.isNotEmpty() -> PENDING_POLL_INTERVAL_MS
                        else -> ONLINE_INTERVAL_MS
                    },
                )

                val hasWork = !serverSyncState.value.isServerReachable || pendingChangeOutbox.value.sendable.isNotEmpty() || hasPending
                if (hasWork && !isAutoSyncHeld) {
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
        AppLogger.info(
            "Scan",
            "Queued scan ${barcode.fullBarcode}",
            buildMap {
                put("changeId", change.id)
                put("barcode", barcode.fullBarcode)
                targetContainerId?.let { put("containerId", it.value) }
                put("queuedChanges", pendingChangeOutbox.value.changes.size.toString())
                put("serverReachable", serverSyncState.value.isServerReachable.toString())
            },
        )

        scope.launch { syncNow() }

        return Result.Success(asLocalEntry(change))
    }

    override suspend fun removeComicBookCollectionEntry(id: ComicBookCollectionEntryId): Result<Unit> {
        loaded.await()

        if (id.value.startsWith(LOCAL_PREFIX)) {
            // Never reached the server: just drop it from the outbox.
            val changeId = id.value.removePrefix(LOCAL_PREFIX)
            dropFromOutbox(changeId)
        } else {
            enqueue(PendingChange.RemoveComicBookCollectionEntry(Uuid.random().toString(), nowMillis(), id.value))
            scope.launch { syncNow() }
        }

        return Result.Success(Unit)
    }

    /** While syncing is paused this does nothing, and says so through [state] rather than failing (FEAT-52). */
    override suspend fun syncNow(): Result<Unit> {
        val stopsBefore = syncStops.value
        return serverSyncMutex.withLock {
            loaded.await()
            if (pendingChangeOutbox.value.isSyncPaused || syncStops.value != stopsBefore) return@withLock Result.Success(Unit)
            isAutoSyncHeld = false
            coroutineScope {
                val run = async { sync() }
                currentSync = run
                try {
                    run.await()
                } catch (e: CancellationException) {
                    // Stopped by the user, unless whoever asked for it has gone too.
                    currentCoroutineContext().ensureActive()
                    isAutoSyncHeld = true
                    Result.Success(Unit)
                } finally {
                    currentSync = null
                }
            }
        }
    }

    private suspend fun sync(): Result<Unit> {
        serverSyncState.update {
            it.copy(
                isSyncing = true,
            )
        }

        try {
            val wasReachable = serverSyncState.value.isServerReachable
            if (!apiClient.isServerReachable()) {
                serverSyncState.update {
                    it.copy(
                        isServerReachable = false,
                    )
                }

                // Once, as it goes: the probe behind this repeats every half minute while away.
                if (wasReachable) AppLogger.warn("Sync", "Server unreachable: working offline", syncFields())

                return Result.Failure(ApplicationError.Offline)
            }

            serverSyncState.update {
                it.copy(
                    isServerReachable = true,
                )
            }
            if (!wasReachable) AppLogger.info("Sync", "Server reachable", syncFields())

            val done = mutableSetOf<String>()

            /** Of [done], those the server will never take. */
            val refused = mutableSetOf<String>()

            var stoppedWith: Result.Failure? = null
            val toSend = pendingChangeOutbox.value.sendable
            for ((index, change) in toSend.withIndex()) {
                if (pendingChangeOutbox.value.isSyncPaused) break
                if (pendingChangeOutbox.value.sendable.none { it.id == change.id }) continue // stopped or paused meanwhile

                outboxRun.update { it.copy(change.id, it.sentIds + change.id, AsyncTaskProgress(index, toSend.size)) }

                when (val result = replay(change)) {
                    is Result.Success<*> -> done += change.id

                    is Result.Failure -> when (result.error) {
                        // Permanent: the server will never accept it. Drop it rather than block the queue.
                        is ApplicationError.InvalidBarcode, is ApplicationError.InvalidInput, ApplicationError.NotFound -> {
                            AppLogger.warn("Sync", "Gave up on a change the server will never take: ${result.error}", changeFields(change))
                            done += change.id
                            refused += change.id
                        }

                        // Transient (connection dropped, signed out, throttled): stop, keep order, retry later.
                        else -> {
                            AppLogger.warn("Sync", "Stopped sending changes, to try again later: ${result.error}", changeFields(change))
                            stoppedWith = result
                            break
                        }
                    }
                }
            }

            outboxRun.update { it.copy(sendingId = null) }

            // Paused part way (FEAT-52): what was sent is sent again, harmlessly, once it's resumed.
            val isPaused = pendingChangeOutbox.value.isSyncPaused

            // Fetch before dropping replayed changes, so queued items don't blink out of the comic book collection
            // between "sent" and "server copy cached". Replays are idempotent if this fetch fails.
            val fresh = if (stoppedWith == null && !isPaused) apiClient.get<CollectionResponse> { url.takeFrom("$API_V1/collection") } else null
            if (fresh is Result.Success) {
                AppLogger.info(
                    "Sync",
                    "Library synced: ${fresh.value.entries.size} comics",
                    syncFields() + mapOf("sentChanges" to (done - refused).size.toString(), "refusedChanges" to refused.size.toString()),
                )
                val previous = comicBookCollectionCache.value
                recordFinishedLookups(previous?.entries.orEmpty(), fresh.value.entries)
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
                recordSentChanges(confirmed, refused)
                updateOutbox { changes -> changes.filterNot { it.id in confirmed } }
                // One the server has but hasn't filed yet can be stopped again: it's only waiting here.
                outboxRun.update { it.copy(sentIds = emptySet()) }
            } else {
                // No fresh copy: drop only completed removals (and hide them in the cache);
                // completed adds stay queued and are safely re-sent next time.
                val removals = pendingChangeOutbox.value.changes.filterIsInstance<PendingChange.RemoveComicBookCollectionEntry>().filter { it.id in done }
                if (removals.isNotEmpty()) {
                    val gone = removals.map { it.entryId }.toSet()
                    recordSentChanges(removals.map { it.id }.toSet(), refused)
                    comicBookCollectionCache.value?.let { persistCache(it.copy(entries = it.entries.filterNot { e -> e.id in gone })) }
                    updateOutbox { changes -> changes.filterNot { c -> removals.any { it.id == c.id } } }
                }
            }

            if (isPaused) return Result.Success(Unit)
            val failure = stoppedWith ?: fresh as? Result.Failure
            taskHistory?.recordFinishedTask(syncSummary(), if (failure == null) AsyncTaskOutcome.DONE else AsyncTaskOutcome.FAILED)
            return failure ?: Result.Success(Unit)
        } finally {
            outboxRun.update { it.copy(sendingId = null, progress = null) }
            serverSyncState.update { it.copy(isSyncing = false) }
        }
    }

    /** Where syncing stands, to log beside what happened (#155). */
    private fun syncFields(): Map<String, String> = buildMap {
        put("queuedChanges", pendingChangeOutbox.value.changes.size.toString())
        serverSyncState.value.lastSyncedAtEpochMillis?.let { put("lastSyncedSecondsAgo", ((nowMillis() - it) / 1_000).toString()) }
    }

    private fun changeFields(change: PendingChange): Map<String, String> = syncFields() + mapOf("changeId" to change.id)

    // ---- tasks (FEAT-52) ----

    override fun observeTasks(): Flow<List<AsyncTask>> = flow {
        loaded.await()
        emitAll(
            combine(
                comicBookCollectionCache,
                pendingChangeOutbox,
                outboxRun,
                serverSyncState.map { it.isSyncing }.distinctUntilChanged(),
            ) { cached, outbox, run, isSyncing -> tasksOf(cached, outbox, run, isSyncing) },
        )
    }

    private fun tasksOf(
        cached: CachedComicBookCollection?,
        outbox: PendingChangeOutbox,
        run: OutboxRun,
        isSyncing: Boolean,
    ): List<AsyncTask> {
        val removedIds = outbox.changes.filterIsInstance<PendingChange.RemoveComicBookCollectionEntry>().map { it.entryId }.toSet()
        val sync = if (isSyncing || outbox.isSyncPaused || outbox.sendable.isNotEmpty()) listOf(syncTask(outbox, run, isSyncing)) else emptyList()
        val changes = outbox.changes.mapNotNull { change -> summaryOf(change, cached)?.let { changeTask(change, it, outbox, run) } }
        val lookups = cached?.entries.orEmpty().filter { it.isBeingLookedUp && it.id !in removedIds }.map(::lookupTask)
        return sync + changes + lookups
    }

    private fun syncSummary() = AsyncTaskSummary(SYNC_TASK_ID, AsyncTaskKind.SYNC_LIBRARY)

    private fun syncTask(
        outbox: PendingChangeOutbox,
        run: OutboxRun,
        isSyncing: Boolean,
    ) = ActionAsyncTask(
        syncSummary().copy(
            status = statusOf(outbox.isSyncPaused, isSyncing),
            progress = run.progress,
            // Waiting, there's no sync to stop; what it would send can be stopped on its own lines.
            canStop = isSyncing && !outbox.isSyncPaused,
        ),
        onPause = { setSyncPaused(true) },
        onResume = {
            setSyncPaused(false)
            scope.launch { syncNow() }
            Result.Success(Unit)
        },
        onStop = {
            currentSync?.let { sync ->
                syncStops.update { it + 1 }
                sync.cancel()
                taskHistory?.recordFinishedTask(syncSummary(), AsyncTaskOutcome.STOPPED)
            }
            Result.Success(Unit)
        },
    )

    private suspend fun setSyncPaused(isPaused: Boolean): Result<Unit> {
        changeOutbox { it.copy(isSyncPaused = isPaused) }
        return Result.Success(Unit)
    }

    /** What [change] shows as; null for the container changes an older version queued, which are never sent. */
    private fun summaryOf(
        change: PendingChange,
        cached: CachedComicBookCollection?,
    ): AsyncTaskSummary? = when (change) {
        is PendingChange.QueueComicBookScan -> AsyncTaskSummary(
            AsyncTaskId("change-${change.id}"),
            AsyncTaskKind.ADD_SCAN,
            subject = listOfNotNull(change.barcode, change.addOn).joinToString(" "),
            startedAtEpochMillis = change.createdAtEpochMillis,
        )

        is PendingChange.RemoveComicBookCollectionEntry -> AsyncTaskSummary(
            AsyncTaskId("change-${change.id}"),
            AsyncTaskKind.REMOVE_COMIC,
            subject = cached?.entries?.firstOrNull { it.id == change.entryId }?.let(::nameOf),
            startedAtEpochMillis = change.createdAtEpochMillis,
        )

        is PendingChange.CreateContainer, is PendingChange.MoveToContainer, is PendingChange.RemoveFromContainer -> null
    }

    private fun changeTask(
        change: PendingChange,
        summary: AsyncTaskSummary,
        outbox: PendingChangeOutbox,
        run: OutboxRun,
    ) = ActionAsyncTask(
        summary.copy(status = statusOf(change.id in outbox.pausedIds, run.sendingId == change.id), canStop = change.id !in run.sentIds),
        onPause = {
            changeOutbox { it.copy(pausedIds = it.pausedIds + change.id) }
            Result.Success(Unit)
        },
        onResume = {
            changeOutbox { it.copy(pausedIds = it.pausedIds - change.id) }
            scope.launch { syncNow() }
            Result.Success(Unit)
        },
        onStop = {
            if (change.id in outboxRun.value.sentIds) {
                Result.Failure(ApplicationError.InvalidInput("Too late to stop: the server already has it."))
            } else {
                dropFromOutbox(change.id)
                Result.Success(Unit)
            }
        },
    )

    private fun lookupSummary(entry: ComicBookCollectionEntryDto) = AsyncTaskSummary(
        AsyncTaskId("lookup-${entry.id}"),
        AsyncTaskKind.LOOK_UP_COMIC,
        subject = nameOf(entry),
        // Whether it's this scan's turn at the catalog is the server's to know.
        status = if (entry.lookupPaused) AsyncTaskStatus.PAUSED else AsyncTaskStatus.WAITING,
        startedAtEpochMillis = entry.addedAtEpochMillis,
    )

    private fun lookupTask(entry: ComicBookCollectionEntryDto) = ActionAsyncTask(
        lookupSummary(entry),
        onPause = { controlLookup(entry, CatalogLookupAction.PAUSE) },
        onResume = { controlLookup(entry, CatalogLookupAction.RESUME) },
        onStop = { controlLookup(entry, CatalogLookupAction.STOP) },
    )

    /** The lookup runs on the server, so this needs it, and holds for every device on the account. */
    private suspend fun controlLookup(
        entry: ComicBookCollectionEntryDto,
        action: CatalogLookupAction,
    ): Result<Unit> {
        val response = apiClient.send {
            method = HttpMethod.Put
            url.takeFrom("$API_V1/collection/${entry.id}/lookup")
            contentType(ContentType.Application.Json)
            setBody(ComicBookCollectionEntryMapper.asCatalogLookupRequest(action))
        }
        val answered = when (response) {
            is Result.Failure -> return response

            is Result.Success -> try {
                response.value.body<ComicBookCollectionEntryDto>()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                return Result.Failure(ApplicationError.Unexpected("Unexpected server response"))
            }
        }
        if (action == CatalogLookupAction.STOP && answered.comicBook == null) {
            taskHistory?.recordFinishedTask(lookupSummary(entry), AsyncTaskOutcome.STOPPED)
        } else {
            recordFinishedLookups(listOf(entry), listOf(answered))
        }
        comicBookCollectionCache.value?.let { cached -> persistCache(cached.copy(entries = cached.entries.map { if (it.id == answered.id) answered else it })) }
        return Result.Success(Unit)
    }

    /** Scans being looked up in [before] that aren't in [now]: found, or not in the catalog. */
    private fun recordFinishedLookups(
        before: List<ComicBookCollectionEntryDto>,
        now: List<ComicBookCollectionEntryDto>,
    ) {
        val nowById = now.associateBy { it.id }
        before.filter { it.isBeingLookedUp }.mapNotNull { nowById[it.id] }.filterNot { it.isBeingLookedUp }.forEach { entry ->
            taskHistory?.recordFinishedTask(lookupSummary(entry), if (entry.comicBook == null) AsyncTaskOutcome.FAILED else AsyncTaskOutcome.DONE)
        }
    }

    private fun recordSentChanges(
        ids: Set<String>,
        refused: Set<String>,
    ) = pendingChangeOutbox.value.changes.filter { it.id in ids }.forEach { change ->
        summaryOf(change, comicBookCollectionCache.value)?.let {
            taskHistory?.recordFinishedTask(it, if (change.id in refused) AsyncTaskOutcome.FAILED else AsyncTaskOutcome.DONE)
        }
    }

    /** Takes a change the server doesn't have out of the outbox: a scan isn't added, and a removed comic comes back. */
    private suspend fun dropFromOutbox(changeId: String) {
        pendingChangeOutbox.value.changes.firstOrNull { it.id == changeId }
            ?.let { summaryOf(it, comicBookCollectionCache.value) }
            ?.let { taskHistory?.recordFinishedTask(it, AsyncTaskOutcome.STOPPED) }
        updateOutbox { changes -> changes.filterNot { it.id == changeId } }
    }

    private fun statusOf(
        isPaused: Boolean,
        isRunning: Boolean,
    ) = when {
        isPaused -> AsyncTaskStatus.PAUSED
        isRunning -> AsyncTaskStatus.RUNNING
        else -> AsyncTaskStatus.WAITING
    }

    private val ComicBookCollectionEntryDto.isBeingLookedUp: Boolean get() = state == PENDING && comicBook == null

    /** The comic once it's known, else the barcode as scanned. */
    private fun nameOf(entry: ComicBookCollectionEntryDto): String =
        entry.comicBook?.let { "${it.series.name} #${it.issueNumber}" } ?: listOf(entry.scannedBarcode.take(UPC_LENGTH), entry.scannedBarcode.drop(UPC_LENGTH))
            .filter { it.isNotEmpty() }.joinToString(" ")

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

    private suspend fun updateOutbox(change: (List<PendingChange>) -> List<PendingChange>) = changeOutbox { outbox ->
        val changes = change(outbox.changes)
        outbox.copy(changes = changes, pausedIds = outbox.pausedIds.filterTo(mutableSetOf()) { id -> changes.any { it.id == id } })
    }

    /** Runs to the end even if the sync doing it is stopped, so what's kept and what's shown never differ. */
    private suspend fun changeOutbox(change: (PendingChangeOutbox) -> PendingChangeOutbox) = withContext(NonCancellable) {
        pendingChangeOutboxMutex.withLock {
            val value = change(pendingChangeOutbox.value)
            // Persist before publishing, so a crash never loses a scan the UI already showed as added.
            store.write(LocalStoreKeys.OUTBOX, json.encodeToString(PendingChangeOutbox.serializer(), value))
            pendingChangeOutbox.value = value
            serverSyncState.update { it.withOutbox(value) }
        }
    }

    private fun SyncState.withOutbox(outbox: PendingChangeOutbox) = copy(
        pendingChanges = outbox.changes.size,
        pausedChanges = outbox.changes.count { it.id in outbox.pausedIds },
        isPaused = outbox.isSyncPaused,
    )

    private suspend fun persistCache(value: CachedComicBookCollection) = withContext(NonCancellable) {
        store.write(LocalStoreKeys.COMIC_BOOK_COLLECTION, json.encodeToString(CachedComicBookCollection.serializer(), value))
        comicBookCollectionCache.value = value
        serverSyncState.update { it.copy(lastSyncedAtEpochMillis = value.syncedAtEpochMillis) }
    }

    private companion object {
        const val LOCAL_PREFIX = "local-"
        const val PENDING = "PENDING"
        const val UPC_LENGTH = 12
        val SYNC_TASK_ID = AsyncTaskId("sync-library")
        const val OFFLINE_PROBE_INTERVAL_MS = 30_000L
        const val PENDING_POLL_INTERVAL_MS = 10_000L
        const val ONLINE_INTERVAL_MS = 60_000L
    }
}
