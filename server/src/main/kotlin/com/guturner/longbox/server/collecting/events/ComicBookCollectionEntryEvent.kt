package com.guturner.longbox.server.collecting.events

import java.time.Instant
import java.util.UUID

sealed interface ComicBookCollectionEntryEvent {
    val entryId: UUID
    val occurredAt: Instant

    data class Scanned(
        override val entryId: UUID,
        override val occurredAt: Instant,
        val code: String,
    ) : ComicBookCollectionEntryEvent

    /** Added from the catalog by title and number, with no barcode and so nothing to look up (FEAT-55). */
    data class AddedWithoutBarcode(
        override val entryId: UUID,
        override val occurredAt: Instant,
        val comicId: Long,
    ) : ComicBookCollectionEntryEvent

    data class LookupSucceeded(
        override val entryId: UUID,
        override val occurredAt: Instant,
        val comicId: Long,
        val ownedCoverName: String?,
    ) : ComicBookCollectionEntryEvent

    data class LookupFailed(
        override val entryId: UUID,
        override val occurredAt: Instant,
        val attempts: Int,
        /** false = will retry; true = exhausted retries or permanently unparseable code */
        val permanent: Boolean,
    ) : ComicBookCollectionEntryEvent

    data class Removed(
        override val entryId: UUID,
        override val occurredAt: Instant,
    ) : ComicBookCollectionEntryEvent

    data class MovedToContainer(
        override val entryId: UUID,
        override val occurredAt: Instant,
        val containerId: UUID,
        val containerKind: String,
    ) : ComicBookCollectionEntryEvent

    data class RemovedFromContainer(
        override val entryId: UUID,
        override val occurredAt: Instant,
    ) : ComicBookCollectionEntryEvent

    /** Fired when addScan hits the copy-count branch (not a new row). */
    data class CopyRescanned(
        override val entryId: UUID,
        override val occurredAt: Instant,
        val newCopyCount: Int,
    ) : ComicBookCollectionEntryEvent
}

/** Where entry events go: the app-wide event bus in production, a recorder in tests. */
fun interface EntryEventPublisher {
    suspend fun publish(event: ComicBookCollectionEntryEvent)
}
