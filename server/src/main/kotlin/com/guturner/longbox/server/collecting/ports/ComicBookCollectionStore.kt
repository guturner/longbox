package com.guturner.longbox.server.collecting.ports

import com.guturner.longbox.domain.collecting.constants.CatalogLookupAction
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookAlias
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import java.time.Instant
import java.util.UUID

data class QueuedScan(
    val entryId: UUID,
    /** Whose scan it is, so the account's own barcode links are used first (FIX-93). */
    val userId: UUID,
    val code: String,
    val attempts: Int,
    val state: ComicBookCollectionEntryLifecycleState,
)

/** An account's own link from a barcode to a catalog issue (FIX-93). */
data class BarcodeLink(
    val issueId: Long,
    val ownedCoverName: String?,
)

interface ComicBookCollectionStore {
    suspend fun list(userId: UUID): List<ComicBookCollectionEntry>

    /** Every comic in anyone's collection, once each: what the background refresh keeps details for (FEAT-45). */
    suspend fun collectedComicBooks(): List<ComicBook>
    suspend fun find(
        userId: UUID,
        entryId: UUID,
    ): ComicBookCollectionEntry?

    /**
     * Returns (entryId, isCopyIncrement). isCopyIncrement is true when the same code was
     * already in the collection and the copy_count was bumped rather than a new row inserted. With [mergeSameCode]
     * false, as for a 1976-1993 newsstand code that may be another year's issue (FIX-101), it's always a new row.
     * A [clientMutationId] seen before is a replay: it returns what it did the first time and changes nothing.
     */
    suspend fun insertPending(
        userId: UUID,
        code: String,
        addedAt: Instant,
        clientMutationId: String?,
        mergeSameCode: Boolean = true,
    ): Pair<UUID, Boolean>

    /**
     * Adds the catalog issue [issueId], which must be cached, to the collection with no barcode, already filed
     * (FEAT-55). Returns (entryId, isCopyIncrement) as [insertPending] does: it's another copy when the user already
     * has the issue without a barcode, while a copy they scanned stays an entry of its own. A [clientMutationId] seen
     * before is a replay here too.
     */
    suspend fun insertWithoutBarcode(
        userId: UUID,
        issueId: Long,
        addedAt: Instant,
        clientMutationId: String?,
    ): Pair<UUID, Boolean>
    suspend fun ping(): Boolean
    suspend fun delete(
        userId: UUID,
        entryId: UUID,
    ): Boolean
    suspend fun countToday(
        userId: UUID,
        since: Instant,
    ): Int
    suspend fun claimNextDue(
        now: Instant,
        maxNotFoundRetries: Int,
    ): QueuedScan?
    suspend fun markResolved(
        entryId: UUID,
        issueId: Long,
        ownedCoverName: String?,
        linkedByHand: Boolean = false,
    )

    /** The account's own link for [code], if it made one (FIX-93). */
    suspend fun barcodeLink(
        userId: UUID,
        code: String,
    ): BarcodeLink?

    /**
     * Links the barcode of [entryId] to [issueId] for its owner, and files that entry and every other copy of theirs
     * with the barcode that the catalog hasn't matched, or that was linked by hand before (FIX-93). Their barcodes
     * stay as scanned. Returns the copies filed, or null when [entryId] isn't the user's. With [everyCopy] false, as
     * for a 1976-1993 newsstand code (FIX-101), only [entryId] is filed and no link is kept for later scans.
     */
    suspend fun linkByHand(
        userId: UUID,
        entryId: UUID,
        issueId: Long,
        ownedCoverName: String?,
        everyCopy: Boolean = true,
    ): List<UUID>?

    /**
     * Removes the link for [entryId]'s barcode: the copies filed by it go back to being looked up in the catalog,
     * which may have been fixed meanwhile (FIX-93). Returns those copies, or null when [entryId] isn't the user's. With
     * [everyCopy] false (FIX-101) only [entryId] goes back.
     */
    suspend fun unlinkByHand(
        userId: UUID,
        entryId: UUID,
        everyCopy: Boolean = true,
    ): List<UUID>?

    /**
     * Pauses, resumes or stops the catalog lookup of [entryId], if it's the user's and still waiting (FEAT-52). Returns
     * whether it was.
     */
    suspend fun controlLookup(
        userId: UUID,
        entryId: UUID,
        action: CatalogLookupAction,
    ): Boolean

    /** The user's copies of the catalog issue [issueId] (FEAT-48); empty when they have none. */
    suspend fun copiesOf(
        userId: UUID,
        issueId: Long,
    ): List<ComicBookCollectionEntry>

    /**
     * Saves [alias] as the user's own title and issue number for [issueId], on every copy of it (FEAT-48). An empty
     * one takes the alias off.
     */
    suspend fun saveAlias(
        userId: UUID,
        issueId: Long,
        alias: ComicBookAlias,
    )

    suspend fun markNotFound(
        entryId: UUID,
        retryAt: Instant,
    )
    suspend fun reschedule(
        entryId: UUID,
        retryAt: Instant,
        countAttempt: Boolean,
    )
}
