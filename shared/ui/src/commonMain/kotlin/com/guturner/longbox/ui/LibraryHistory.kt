package com.guturner.longbox.ui

import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionQueryFilter
import com.guturner.longbox.domain.sorting.entities.Container

/** What one library screen shows: a container's comics, or the whole collection, filtered. */
internal data class LibraryView(
    val container: Container? = null,
    val filter: ComicBookCollectionQueryFilter = ComicBookCollectionQueryFilter(),
)

/**
 * Each library screen on the back stack keeps its own view (FIX-74). The app has one library view model, so
 * before this, opening a story arc or a creator's comics overwrote the container the user came from, and back
 * couldn't return to it. Now every library screen is its own back stack entry, keyed here by the entry's id:
 * leaving one remembers what it showed, and coming back to it shows that again.
 */
internal class LibraryHistory {

    private val views = mutableMapOf<String, LibraryView>()
    private var next: LibraryView? = null

    /** The view the next library screen opened will show. */
    fun prepare(view: LibraryView) {
        next = view
    }

    /** A library screen is being left (it may come back); [filter] is what it shows now, search and facets included. */
    fun leave(
        key: String,
        filter: ComicBookCollectionQueryFilter,
    ) {
        views[key]?.let { views[key] = it.copy(filter = filter) }
    }

    /** A library screen is showing: what it showed before, or for a new one, the prepared view (else everything). */
    fun enter(key: String): LibraryView = views.getOrPut(key) { (next ?: LibraryView()).also { next = null } }

    /** Forgets the screens that are no longer on the back stack. */
    fun retainOnly(keys: Set<String>) {
        views.keys.retainAll(keys)
    }

    internal val size: Int get() = views.size
}
