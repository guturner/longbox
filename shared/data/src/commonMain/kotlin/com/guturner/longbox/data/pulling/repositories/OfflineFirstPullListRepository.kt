package com.guturner.longbox.data.pulling.repositories

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.pulling.dtos.PullListChangeDto
import com.guturner.longbox.contract.pulling.dtos.PullListChangesRequest
import com.guturner.longbox.contract.pulling.dtos.PullListMarkDto
import com.guturner.longbox.contract.pulling.dtos.PullListMarkKind
import com.guturner.longbox.contract.pulling.dtos.PullListResponse
import com.guturner.longbox.contract.pulling.mappers.PullListMapper
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.constants.LocalStoreKeys
import com.guturner.longbox.data.common.stores.KeyValueStore
import com.guturner.longbox.data.pulling.entities.StoredPullList
import com.guturner.longbox.data.pulling.entities.StoredPullListChecks
import com.guturner.longbox.data.pulling.mappers.LegacyPullListMapper
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.matches
import com.guturner.longbox.domain.pulling.repositories.PullListRepository
import io.ktor.client.call.body
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.takeFrom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer

/**
 * The account's pull list, the same on every device (FIX-70).
 *
 * Changes show at once and are queued, then sent to the server in order; one made while the server
 * can't be reached waits for the next refresh. Every change says what the result should be (add this
 * entry, mark this comic skipped), so changes from several devices merge instead of overwriting each
 * other. Whatever the server answers becomes the pull list, with any newer unsent changes on top.
 */
class OfflineFirstPullListRepository(
    private val apiClient: LongboxApiClient,
    private val store: KeyValueStore,
    scope: CoroutineScope,
) : PullListRepository {

    private val json = apiClient.json

    /** The server's pull list as last seen, with this device's unsent changes applied. */
    private val pullList = MutableStateFlow(PullListResponse())

    /** Changes the server hasn't confirmed yet, oldest first. */
    private var pending: List<PullListChangeDto> = emptyList()

    /** Guards [pullList] and [pending] together. */
    private val stateMutex = Mutex()

    /** One request at a time, so changes reach the server in the order they were made. */
    private val sendMutex = Mutex()

    private val loaded = scope.async { load() }

    init {
        scope.launch { refreshPullList() }
    }

    override fun observePullList(): Flow<List<PullListEntry>> = pullList.map { it.entries.map(PullListMapper::asPullListEntry) }.distinctUntilChanged()

    override suspend fun addToPullList(entry: PullListEntry) = change { PullListChangeDto.AddEntry(PullListMapper.asPullListEntryDto(entry)) }

    override suspend fun removeFromPullList(entry: PullListEntry) = change { PullListChangeDto.RemoveEntry(PullListMapper.asPullListEntryDto(entry)) }

    override suspend fun isComicBookOnPullList(comicBook: ComicBook): Boolean {
        loaded.await()
        return pullList.value.entries.any { PullListMapper.asPullListEntry(it).matches(comicBook) }
    }

    override fun observeThisWeekPickUps(weekStart: CalendarDate): Flow<Set<ComicBookId>> = marked(weekStart, PullListMarkKind.PICKED_UP)

    override suspend fun togglePickedUp(
        weekStart: CalendarDate,
        comicBookId: ComicBookId,
    ) = toggle(PullListMarkDto(weekStart.toString(), comicBookId.value, PullListMarkKind.PICKED_UP))

    override fun observeThisWeekSkips(weekStart: CalendarDate): Flow<Set<ComicBookId>> = marked(weekStart, PullListMarkKind.SKIPPED)

    override suspend fun toggleSkipped(
        weekStart: CalendarDate,
        comicBookId: ComicBookId,
    ) = toggle(PullListMarkDto(weekStart.toString(), comicBookId.value, PullListMarkKind.SKIPPED))

    override suspend fun refreshPullList(): Result<Unit> {
        loaded.await()
        when (val sent = send()) {
            is Result.Failure -> return sent

            // The server answered with the whole pull list, so there's nothing left to fetch.
            is Result.Success -> if (sent.value) return Result.Success(Unit)
        }
        return when (val fetched = apiClient.get<PullListResponse> { url.takeFrom("$API_V1/pull-list") }) {
            is Result.Success -> {
                stateMutex.withLock { savePullList(pending.fold(fetched.value) { list, change -> list.applying(change) }) }
                Result.Success(Unit)
            }

            is Result.Failure -> fetched
        }
    }

    private fun marked(
        weekStart: CalendarDate,
        kind: PullListMarkKind,
    ): Flow<Set<ComicBookId>> = pullList.map { list ->
        list.marks.filter { it.weekStart == weekStart.toString() && it.kind == kind }.mapTo(mutableSetOf()) { ComicBookId(it.comicBookId) }
    }.distinctUntilChanged()

    private suspend fun toggle(mark: PullListMarkDto) = change { list -> PullListChangeDto.Mark(mark, marked = mark !in list.marks) }

    /** Applies the change [make] decides on against the current pull list, then tries to send it. */
    private suspend fun change(make: (PullListResponse) -> PullListChangeDto) {
        loaded.await()
        stateMutex.withLock {
            val change = make(pullList.value)
            savePending(pending + change)
            savePullList(pullList.value.applying(change))
        }
        send()
    }

    /**
     * Sends the pending changes. Returns true when the server took them and answered with the pull
     * list, false when there was nothing to send. Changes the server will never accept are dropped.
     */
    private suspend fun send(): Result<Boolean> = sendMutex.withLock {
        val sending = stateMutex.withLock { pending }
        if (sending.isEmpty()) return@withLock Result.Success(false)

        val response = apiClient.send {
            method = HttpMethod.Post
            url.takeFrom("$API_V1/pull-list/changes")
            contentType(ContentType.Application.Json)
            setBody(PullListChangesRequest(sending))
        }
        val saved = when (response) {
            is Result.Failure -> {
                if (response.error is ApplicationError.InvalidInput) {
                    // Retrying can't help; the next refresh shows the pull list as the server has it.
                    stateMutex.withLock { savePending(pending.drop(sending.size)) }
                }
                return@withLock response
            }

            is Result.Success -> try {
                response.value.body<PullListResponse>()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                return@withLock Result.Failure(ApplicationError.Unexpected("Unexpected server response"))
            }
        }
        stateMutex.withLock {
            // Changes made while the request was out are still pending; they go on top.
            val newer = pending.drop(sending.size)
            savePending(newer)
            savePullList(newer.fold(saved) { list, change -> list.applying(change) })
        }
        Result.Success(true)
    }

    private suspend fun load() {
        pullList.value = read(LocalStoreKeys.PULL_LIST, PullListResponse.serializer()) ?: PullListResponse()
        pending = read(LocalStoreKeys.PENDING_PULL_LIST_CHANGES, ListSerializer(PullListChangeDto.serializer())).orEmpty()
        carryOverDeviceOnlyPullList()
    }

    /**
     * Before the pull list synced, each device kept its own. Send it up once as changes: they merge
     * into the account's pull list, so nothing any device had is lost.
     */
    private suspend fun carryOverDeviceOnlyPullList() {
        val entries = read(LocalStoreKeys.LEGACY_PULL_LIST, StoredPullList.serializer())?.entries.orEmpty()
        val pickUps = read(LocalStoreKeys.LEGACY_PULL_LIST_PICK_UPS, StoredPullListChecks.serializer())?.weeks.orEmpty()
        val skips = read(LocalStoreKeys.LEGACY_PULL_LIST_SKIPS, StoredPullListChecks.serializer())?.weeks.orEmpty()
        val changes = entries.map { PullListChangeDto.AddEntry(PullListMapper.asPullListEntryDto(LegacyPullListMapper.toDomain(it))) } +
            pickUps.asMarks(PullListMarkKind.PICKED_UP) +
            skips.asMarks(PullListMarkKind.SKIPPED)
        if (changes.isNotEmpty()) {
            savePending(pending + changes)
            savePullList(changes.fold(pullList.value) { list, change -> list.applying(change) })
        }
        listOf(LocalStoreKeys.LEGACY_PULL_LIST, LocalStoreKeys.LEGACY_PULL_LIST_PICK_UPS, LocalStoreKeys.LEGACY_PULL_LIST_SKIPS).forEach { store.delete(it) }
    }

    private fun Map<String, List<Long>>.asMarks(kind: PullListMarkKind) = flatMap { (weekStart, ids) ->
        ids.map { PullListChangeDto.Mark(PullListMarkDto(weekStart, it, kind), marked = true) }
    }

    private suspend fun <T> read(
        key: String,
        serializer: KSerializer<T>,
    ): T? = store.read(key)?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }

    private suspend fun savePending(value: List<PullListChangeDto>) {
        store.write(LocalStoreKeys.PENDING_PULL_LIST_CHANGES, json.encodeToString(ListSerializer(PullListChangeDto.serializer()), value))
        pending = value
    }

    private suspend fun savePullList(value: PullListResponse) {
        store.write(LocalStoreKeys.PULL_LIST, json.encodeToString(PullListResponse.serializer(), value))
        pullList.value = value
    }
}

/** [this] with [change] made, the same way the server makes it. */
internal fun PullListResponse.applying(change: PullListChangeDto): PullListResponse = when (change) {
    is PullListChangeDto.AddEntry -> {
        val key = PullListMapper.keyOf(change.entry)
        val index = entries.indexOfFirst { PullListMapper.keyOf(it) == key }
        copy(entries = if (index < 0) entries + change.entry else entries.toMutableList().also { it[index] = change.entry })
    }

    is PullListChangeDto.RemoveEntry -> {
        val key = PullListMapper.keyOf(change.entry)
        copy(entries = entries.filterNot { PullListMapper.keyOf(it) == key })
    }

    is PullListChangeDto.Mark -> copy(marks = if (change.marked) (marks - change.mark) + change.mark else marks - change.mark)
}
