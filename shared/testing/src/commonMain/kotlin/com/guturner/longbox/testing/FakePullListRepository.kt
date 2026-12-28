package com.guturner.longbox.testing

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.key
import com.guturner.longbox.domain.pulling.entities.matches
import com.guturner.longbox.domain.pulling.repositories.PullListRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * The account's pull list in memory, by the rules [PullListRepositoryContract] holds both this and the real one to:
 * [entries], pick-ups and skips are observable, an entry is known by its key, and pick-ups and skips are kept per week.
 */
class FakePullListRepository(initial: List<PullListEntry> = emptyList()) : PullListRepository {
    val entries = MutableStateFlow(initial)
    var refreshes = 0
    private val pickUpsByWeekStart = mutableMapOf<CalendarDate, MutableStateFlow<Set<ComicBookId>>>()
    private val skipsByWeekStart = mutableMapOf<CalendarDate, MutableStateFlow<Set<ComicBookId>>>()

    /** The comics picked up in the week starting [weekStart]. */
    fun pickedUp(weekStart: CalendarDate): Set<ComicBookId> = pickUps(weekStart).value

    /** The comics skipped in the week starting [weekStart]. */
    fun skipped(weekStart: CalendarDate): Set<ComicBookId> = skips(weekStart).value

    private fun pickUps(weekStart: CalendarDate) = pickUpsByWeekStart.getOrPut(weekStart) { MutableStateFlow(emptySet()) }
    private fun skips(weekStart: CalendarDate) = skipsByWeekStart.getOrPut(weekStart) { MutableStateFlow(emptySet()) }

    private fun MutableStateFlow<Set<ComicBookId>>.toggle(id: ComicBookId) = update { if (id in it) it - id else it + id }

    override fun observePullList(): Flow<List<PullListEntry>> = entries
    override suspend fun addToPullList(entry: PullListEntry) = entries.update { all ->
        if (all.any { it.key == entry.key }) all.map { if (it.key == entry.key) entry else it } else all + entry
    }
    override suspend fun removeFromPullList(entry: PullListEntry) = entries.update { all -> all.filterNot { it.key == entry.key } }
    override suspend fun refreshPullList(): Result<Unit> {
        refreshes++
        return Result.Success(Unit)
    }
    override suspend fun isComicBookOnPullList(comicBook: ComicBook): Boolean = entries.value.any { it.matches(comicBook) }
    override fun observeThisWeekPickUps(weekStart: CalendarDate): Flow<Set<ComicBookId>> = pickUps(weekStart)
    override suspend fun togglePickedUp(
        weekStart: CalendarDate,
        comicBookId: ComicBookId,
    ) = pickUps(weekStart).toggle(comicBookId)
    override fun observeThisWeekSkips(weekStart: CalendarDate): Flow<Set<ComicBookId>> = skips(weekStart)
    override suspend fun toggleSkipped(
        weekStart: CalendarDate,
        comicBookId: ComicBookId,
    ) = skips(weekStart).toggle(comicBookId)
}
