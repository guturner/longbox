package com.guturner.longbox.domain.pulling.repositories

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import kotlinx.coroutines.flow.Flow

/**
 * The user's pull list and what they've picked up or skipped each week. It belongs to the account,
 * so every device shows the same one; changes show at once and are saved to the server, or kept
 * until it can be reached.
 */
interface PullListRepository {
    /** Emits the current list whenever it changes. */
    fun observePullList(): Flow<List<PullListEntry>>

    /** Adds [entry], replacing any entry with the same [PullListEntry.key]. */
    suspend fun addToPullList(entry: PullListEntry)
    suspend fun removeFromPullList(entry: PullListEntry)

    /** Saves any changes still waiting for the server, then takes the account's latest pull list. */
    suspend fun refreshPullList(): Result<Unit>

    /** True if [comicBook] is covered by any entry on the pull list. */
    suspend fun isComicBookOnPullList(comicBook: ComicBook): Boolean

    /**
     * Emits the set of comic IDs the user has picked up for the week starting on [weekStart].
     */
    fun observeThisWeekPickUps(weekStart: CalendarDate): Flow<Set<ComicBookId>>

    /** Adds [comicBookId] to the week's picked up list or removes it if already present. */
    suspend fun togglePickedUp(
        weekStart: CalendarDate,
        comicBookId: ComicBookId,
    )

    /**
     * Emits the set of comic IDs the user has explicitly skipped (not buying) for the week.
     */
    fun observeThisWeekSkips(weekStart: CalendarDate): Flow<Set<ComicBookId>>

    /** Adds [comicBookId] to the week's skip set, or removes it if already present (undo). */
    suspend fun toggleSkipped(
        weekStart: CalendarDate,
        comicBookId: ComicBookId,
    )
}
