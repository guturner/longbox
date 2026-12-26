package com.guturner.longbox.presentation.collecting.states

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.session.entities.SyncState
import com.guturner.longbox.domain.sorting.entities.BoxItem
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionFacets
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionQuery
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.presentation.common.UiMessage
import com.guturner.longbox.presentation.sorting.states.CollectionTimeline
import com.guturner.longbox.presentation.sorting.states.SearchState

data class ComicBookCollectionState(
    val comicBookCollectionEntries: List<ComicBookCollectionEntry> = emptyList(),
    val facets: ComicBookCollectionFacets = ComicBookCollectionFacets.EMPTY,
    val query: ComicBookCollectionQuery = ComicBookCollectionQuery(),
    val totalInCollection: Int = 0,
    val pendingCount: Int = 0,
    val isRefreshing: Boolean = false,
    val message: UiMessage? = null,
    val sync: SyncState = SyncState(isServerReachable = false, pendingChanges = 0, lastSyncedAtEpochMillis = null),
    val userSortSpec: ComicBookCollectionSortSpec? = null,
    val selectedEntries: List<ComicBookCollectionEntryId> = emptyList(),
    val pendingMoveEntries: Set<ComicBookCollectionEntryId> = emptySet(),
    /** The search bar: its text, look-ahead suggestions, and any problem with the query (FIX-78). */
    val search: SearchState = SearchState(),
    /** The box in view, whole, whose dividers show and can be added to (FEAT-47); null otherwise. */
    val box: Container? = null,
    /** What the box view shows front to back: the comics, with the [box]'s dividers between them (FEAT-47). */
    val boxItems: List<BoxItem> = emptyList(),
    /** The scroll bar's timeline (FEAT-43): by the user's top sort level, else the library's order; null when empty. */
    val timeline: CollectionTimeline? = null,
) {
    val isInSelectionMode: Boolean get() = selectedEntries.isNotEmpty()

    /** Banner shown below the filter row; null when everything is synced and reachable. */
    val syncBanner: String?
        get() = when {
            sync.isPaused && sync.pendingChanges > 0 -> "Syncing is paused · ${sync.pendingChanges} change(s) queued"

            sync.isPaused -> "Syncing is paused"

            !sync.isServerReachable && sync.pendingChanges > 0 ->
                "Can't reach server · ${sync.pendingChanges} change(s) queued · open Tailscale to sync"

            !sync.isServerReachable ->
                "Can't reach server · showing cached library · open Tailscale to connect"

            sync.pendingChanges > sync.pausedChanges -> "Syncing ${sync.pendingChanges - sync.pausedChanges} change(s)…"

            sync.pausedChanges > 0 -> "${sync.pausedChanges} change(s) paused"

            else -> null
        }
}
