package com.guturner.longbox.data.pulling.repositories

import com.guturner.longbox.data.common.stores.KeyValueStore
import com.guturner.longbox.data.pulling.entities.StoredPullList
import com.guturner.longbox.data.pulling.entities.StoredPullListChecks
import com.guturner.longbox.data.pulling.mappers.PullListMapper.toDomain
import com.guturner.longbox.data.pulling.mappers.PullListMapper.toStored
import com.guturner.longbox.domain.collecting.entities.CalendarDate
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.matches
import com.guturner.longbox.domain.pulling.repositories.PullListRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json

private val json = Json { ignoreUnknownKeys = true }

private const val LIST_KEY = "pull-list-v1"
private const val CHECKS_KEY = "pull-list-checks-v1"
private const val SKIPS_KEY = "pull-list-skips-v1"

class KeyValueStorePullListRepository(
    private val store: KeyValueStore,
    appScope: CoroutineScope,
    /** Returns the current epoch millisecond; used to prune stale weekly entries on load. */
    private val nowMillis: () -> Long = { 0L },
    private val pruneWeeksOlderThan: Int = 8,
) : PullListRepository {

    private val state = MutableStateFlow<List<PullListEntry>>(emptyList())

    // weekStart.toString() → Set<ComicId>
    private val checks = MutableStateFlow<Map<String, Set<Long>>>(emptyMap())
    private val skips = MutableStateFlow<Map<String, Set<Long>>>(emptyMap())

    // Deferred so callers can await initial load before mutating state; avoids overwriting
    // previously-saved entries when the user acts before the first disk read completes.
    private val loadCompleted = appScope.async { load() }

    private suspend fun load() {
        store.read(LIST_KEY)
            ?.let { runCatching { json.decodeFromString(StoredPullList.serializer(), it) }.getOrNull() }
            ?.let { state.value = it.entries.map { e -> e.toDomain() } }

        val cutoff = CalendarDate.ofEpochDay(nowMillis() / 86_400_000L).plusDays(-(pruneWeeksOlderThan * 7L))

        store.read(CHECKS_KEY)
            ?.let { runCatching { json.decodeFromString(StoredPullListChecks.serializer(), it) }.getOrNull() }
            ?.let { stored ->
                val pruned = stored.weeks.filterKeys { key -> !isOlderThan(key, cutoff) }
                checks.value = pruned.mapValues { (_, ids) -> ids.toSet() }
                // Persist pruned version if anything was dropped.
                if (pruned.size < stored.weeks.size) {
                    store.write(CHECKS_KEY, json.encodeToString(StoredPullListChecks.serializer(), StoredPullListChecks(pruned)))
                }
            }

        store.read(SKIPS_KEY)
            ?.let { runCatching { json.decodeFromString(StoredPullListChecks.serializer(), it) }.getOrNull() }
            ?.let { stored ->
                val pruned = stored.weeks.filterKeys { key -> !isOlderThan(key, cutoff) }
                skips.value = pruned.mapValues { (_, ids) -> ids.toSet() }
                if (pruned.size < stored.weeks.size) {
                    store.write(SKIPS_KEY, json.encodeToString(StoredPullListChecks.serializer(), StoredPullListChecks(pruned)))
                }
            }
    }

    /** Returns true if [weekKey] (ISO date string) is strictly before [cutoff]. */
    private fun isOlderThan(
        weekKey: String,
        cutoff: CalendarDate,
    ): Boolean {
        val date = CalendarDate.parse(weekKey) ?: return false
        return date < cutoff
    }

    override fun observePullList(): Flow<List<PullListEntry>> = state.asStateFlow()

    override suspend fun addToPullList(entry: PullListEntry) {
        loadCompleted.await()
        state.update { current -> if (current.any { it == entry }) current else current + entry }
        persistList()
    }

    override suspend fun removeFromPullList(entry: PullListEntry) {
        loadCompleted.await()
        state.update { it.filterNot { e -> e == entry } }
        persistList()
    }

    override suspend fun isComicBookOnPullList(comicBook: ComicBook): Boolean = state.value.any { it.matches(comicBook) }

    override fun observeThisWeekPickUps(weekStart: CalendarDate): Flow<Set<ComicBookId>> =
        checks.map { map -> map[weekStart.toString()]?.map { ComicBookId(it) }?.toSet() ?: emptySet() }

    override suspend fun togglePickedUp(
        weekStart: CalendarDate,
        comicBookId: ComicBookId,
    ) {
        val key = weekStart.toString()
        checks.update { map ->
            val current = map[key] ?: emptySet()
            val updated = if (comicBookId.value in current) current - comicBookId.value else current + comicBookId.value
            map + (key to updated)
        }
        persistChecks()
    }

    private suspend fun persistList() {
        val stored = StoredPullList(state.value.map { it.toStored() })
        store.write(LIST_KEY, json.encodeToString(StoredPullList.serializer(), stored))
    }

    override fun observeThisWeekSkips(weekStart: CalendarDate): Flow<Set<ComicBookId>> =
        skips.map { map -> map[weekStart.toString()]?.map { ComicBookId(it) }?.toSet() ?: emptySet() }

    override suspend fun toggleSkipped(
        weekStart: CalendarDate,
        comicBookId: ComicBookId,
    ) {
        val key = weekStart.toString()
        skips.update { map ->
            val current = map[key] ?: emptySet()
            val updated = if (comicBookId.value in current) current - comicBookId.value else current + comicBookId.value
            map + (key to updated)
        }
        persistSkips()
    }

    private suspend fun persistChecks() {
        val stored = StoredPullListChecks(checks.value.mapValues { (_, ids) -> ids.toList() })
        store.write(CHECKS_KEY, json.encodeToString(StoredPullListChecks.serializer(), stored))
    }

    private suspend fun persistSkips() {
        val stored = StoredPullListChecks(skips.value.mapValues { (_, ids) -> ids.toList() })
        store.write(SKIPS_KEY, json.encodeToString(StoredPullListChecks.serializer(), stored))
    }
}
