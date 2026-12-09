package com.guturner.longbox.domain.collecting.entities

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState

/**
 * How many scans are still waiting on something (FEAT-39): saved on the device for upload, being looked up
 * in the catalog, or not found there and not yet removed. Resolved and deleted entries don't count.
 */
data class PendingScanSummary(
    val savedOffline: Int = 0,
    val processing: Int = 0,
    val lookupFailed: Int = 0,
) {
    val total: Int get() = savedOffline + processing + lookupFailed

    /** Nothing waiting, so there's nothing to show. */
    val isEmpty: Boolean get() = total == 0

    companion object {
        /** Counts [entries] the same way their placeholder covers label them (FEAT-38). */
        fun of(entries: List<ComicBookCollectionEntry>): PendingScanSummary {
            val waiting = entries.filter {
                it.comicBook == null && it.state != ComicBookCollectionEntryLifecycleState.DELETED
            }
            val savedOffline = waiting.count { it.isQueuedOnDevice }
            val lookupFailed = waiting.count { it.isFailedLookup }
            return PendingScanSummary(
                savedOffline = savedOffline,
                processing = waiting.size - savedOffline - lookupFailed,
                lookupFailed = lookupFailed,
            )
        }
    }
}

/** On the server, with no catalog match even after retries; still in the collection until removed. */
val ComicBookCollectionEntry.isFailedLookup: Boolean
    get() = comicBook == null && !isQueuedOnDevice && state == ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED
