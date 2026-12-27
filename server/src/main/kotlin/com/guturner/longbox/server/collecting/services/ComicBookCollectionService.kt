package com.guturner.longbox.server.collecting.services

import com.guturner.longbox.domain.collecting.constants.CatalogLookupAction
import com.guturner.longbox.domain.collecting.entities.ComicBookAlias
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogRepository
import com.guturner.longbox.domain.collecting.usecases.EnrichComicBooksUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.scanning.results.ComicBookBarcodeParseResult
import com.guturner.longbox.domain.scanning.usecases.ResolveBarcodeUseCase
import com.guturner.longbox.server.collecting.events.ComicBookCollectionEntryEvent
import com.guturner.longbox.server.collecting.events.EntryEventPublisher
import com.guturner.longbox.server.collecting.ports.ComicBookCollectionStore
import com.guturner.longbox.server.collecting.ports.EntryContainerAssigner
import com.guturner.longbox.server.collecting.ports.EntryMoveResult
import com.guturner.longbox.server.tagging.services.UserStoryArcService
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** Application service for the collection. Re-validates every barcode: never trust the client. */
class ComicBookCollectionService(
    private val store: ComicBookCollectionStore,
    private val worker: ScanWorker,
    private val events: EntryEventPublisher,
    private val now: () -> Instant = Instant::now,
    private val containerAssigner: EntryContainerAssigner? = null,
    /** Told when a removed comic leaves its container, so an unnamed one can rename itself (FEAT-37). */
    private val containerContents: ContainerContentsListener? = null,
    /** Summaries and story arcs from the providers `integrations.yml` lists; null keeps the catalog's own (FEAT-45). */
    private val enrichComicBooks: EnrichComicBooksUseCase? = null,
    /** Puts the comics' catalog arcs on the user's arcs list as they're listed (FEAT-46); null leaves the list alone. */
    private val userStoryArcs: UserStoryArcService? = null,
    /** Where a scan linked by hand finds its comic (FIX-93); null when linking isn't offered. */
    private val catalog: ComicBookCatalogRepository? = null,
) {

    /**
     * The user's collection, with the summaries and story arcs already known: a list never waits on a provider. The
     * arcs its comics are in go on the user's arcs list, so a comic added, or one whose arcs were just looked up,
     * brings its arcs with it (FEAT-46).
     */
    suspend fun list(userId: UUID): List<ComicBookCollectionEntry> {
        val entries = withKnownDetails(store.list(userId))
        userStoryArcs?.addCatalogArcs(userId, entries.flatMap { it.comicBook?.storyArcs.orEmpty() })
        return entries
    }

    private suspend fun withKnownDetails(entries: List<ComicBookCollectionEntry>): List<ComicBookCollectionEntry> {
        val enrich = enrichComicBooks ?: return entries
        val enriched = enrich.cached(entries.mapNotNull { it.comicBook }.distinctBy { it.id }).associateBy { it.id }
        return entries.map { entry -> entry.comicBook?.let { comic -> entry.copy(comicBook = enriched[comic.id]) } ?: entry }
    }

    suspend fun queueAddScan(
        userId: UUID,
        barcode: String,
        addOn: String?,
        clientMutationId: String? = null,
        scannedAtEpochMillis: Long? = null,
        targetContainerId: UUID? = null,
    ): Result<ComicBookCollectionEntry> {
        val barcode = when (val parsed = ComicBookBarcode.parse(barcode, addOn)) {
            is ComicBookBarcodeParseResult.Invalid -> return Result.Failure(ApplicationError.InvalidBarcode(parsed.error))
            is ComicBookBarcodeParseResult.Valid -> parsed.barcode
        }
        // Abuse ceiling (OWASP API4:2023 unrestricted resource consumption); generous for a box-scanning session.
        if (store.countToday(userId, now().minus(Duration.ofDays(1))) >= MAX_SCANS_PER_DAY) {
            return Result.Failure(ApplicationError.RateLimited(retryAfterSeconds = 3_600))
        }
        if (clientMutationId != null && (clientMutationId.length > 64 || !clientMutationId.all { it.isLetterOrDigit() || it == '-' })) {
            return Result.Failure(ApplicationError.InvalidInput("Invalid clientMutationId."))
        }
        // Keep the time it was scanned in the shop, not the time the phone got home; reject clock nonsense.
        val addedAt = scannedAtEpochMillis?.let(Instant::ofEpochMilli)
            ?.takeIf { it.isBefore(now().plusSeconds(300)) && it.isAfter(now().minus(Duration.ofDays(365))) }
            ?: now()
        // A newsstand code names only a month (FIX-101): another scan of it may be another year's issue, so its own copy.
        val (id, isCopyIncrement) = store.insertPending(userId, barcode.fullBarcode, addedAt, clientMutationId, mergeSameCode = !barcode.isPeriodical)
        val entry = store.find(userId, id)
        if (isCopyIncrement) {
            val newCopyCount = entry?.copyCount ?: 1
            events.publish(ComicBookCollectionEntryEvent.CopyRescanned(id, now(), newCopyCount))
        } else {
            events.publish(ComicBookCollectionEntryEvent.Scanned(id, now(), barcode.fullBarcode))
            worker.wakeUp()
        }
        // Atomically assign the container requested by the client (best-effort: scan succeeds even if the
        // container id is invalid or doesn't belong to this user — the entry just lands unorganised).
        // A copy of a filed comic stays with it; one of an unfiled comic is filed, or the device would re-send it forever.
        val isFiledAlready = isCopyIncrement && entry?.containerId != null
        if (!isFiledAlready && targetContainerId != null) fileScan(userId, id, targetContainerId)
        return store.find(userId, id)?.let { Result.Success(it) } ?: Result.Failure(ApplicationError.Unexpected("insert failed"))
    }

    /**
     * Files a new scan where the client asked. A box filled meanwhile (say, by scans queued on
     * another device) can't take it, but a scan is never lost: it goes to the Overflow box (FIX-72).
     */
    private suspend fun fileScan(
        userId: UUID,
        entryId: UUID,
        containerId: UUID,
    ) {
        val assigner = containerAssigner ?: return
        if (assigner.moveEntry(userId, entryId, containerId) is EntryMoveResult.ContainerFull) {
            assigner.moveEntryToOverflow(userId, entryId)
        }
    }

    suspend fun remove(
        userId: UUID,
        id: UUID,
    ): Result<Unit> {
        val leaving = containerContents?.containerOf(userId, id)
        return if (store.delete(userId, id)) {
            events.publish(ComicBookCollectionEntryEvent.Removed(id, now()))
            containerContents?.contentsChanged(userId, leaving)
            Result.Success(Unit)
        } else {
            Result.Failure(ApplicationError.NotFound)
        }
    }

    /**
     * Files the entry [id] as the catalog's comic [comicId], chosen by hand because the catalog didn't recognise its
     * barcode (FIX-93). The account's other copies with that barcode follow, and so do later scans of it. A copy the
     * catalog matched itself can't be linked: its barcode isn't the catalog's problem.
     */
    suspend fun linkByHand(
        userId: UUID,
        id: UUID,
        comicId: Long,
    ): Result<ComicBookCollectionEntry> {
        val entry = store.find(userId, id) ?: return Result.Failure(ApplicationError.NotFound)
        if (entry.comicBook != null && !entry.isLinkedByHand) {
            return Result.Failure(ApplicationError.InvalidInput("The catalog already matched this copy's barcode."))
        }
        val catalog = catalog ?: return Result.Failure(ApplicationError.Unexpected("Linking by hand isn't set up"))
        // Fetching it also caches it, which the link needs: copies show the cached comic.
        val comic = when (val found = catalog.findComicBookById(ComicBookId(comicId))) {
            is Result.Failure -> return found
            is Result.Success -> found.value
        }
        val barcode = (ComicBookBarcode.parse(entry.scannedBarcode) as? ComicBookBarcodeParseResult.Valid)?.barcode
        val ownedCoverName = barcode?.let { ResolveBarcodeUseCase.resolved(comic, it).ownedCoverName }
        // A newsstand code's link is this copy's alone: the same code's other copies may be other years' (FIX-101).
        val everyCopy = barcode?.isPeriodical != true
        val filed = store.linkByHand(userId, id, comic.id.value, ownedCoverName, everyCopy) ?: return Result.Failure(ApplicationError.NotFound)
        filed.forEach { copy ->
            events.publish(ComicBookCollectionEntryEvent.LookupSucceeded(copy, now(), comic.id.value, ownedCoverName))
            // Its title is known now, so it counts toward the name of the container it's in.
            containerContents?.entryChanged(copy)
        }
        return store.find(userId, id)?.let { Result.Success(it) } ?: Result.Failure(ApplicationError.NotFound)
    }

    /** Undoes [linkByHand] for [id]'s barcode: its copies are looked up in the catalog again (FIX-93). */
    suspend fun unlinkByHand(
        userId: UUID,
        id: UUID,
    ): Result<ComicBookCollectionEntry> {
        val entry = store.find(userId, id) ?: return Result.Failure(ApplicationError.NotFound)
        val everyCopy = (ComicBookBarcode.parse(entry.scannedBarcode) as? ComicBookBarcodeParseResult.Valid)?.barcode?.isPeriodical != true
        val requeued = store.unlinkByHand(userId, id, everyCopy) ?: return Result.Failure(ApplicationError.NotFound)
        requeued.forEach { containerContents?.entryChanged(it) }
        if (requeued.isNotEmpty()) worker.wakeUp()
        return store.find(userId, id)?.let { Result.Success(it) } ?: Result.Failure(ApplicationError.NotFound)
    }

    /**
     * Pauses, resumes or stops the catalog lookup of the scan [id] (FEAT-52), and answers the entry as it now stands:
     * one the catalog matched meanwhile stays matched.
     */
    suspend fun controlLookup(
        userId: UUID,
        id: UUID,
        action: CatalogLookupAction,
    ): Result<ComicBookCollectionEntry> {
        if (store.controlLookup(userId, id, action) && action == CatalogLookupAction.RESUME) worker.wakeUp()
        return store.find(userId, id)?.let { Result.Success(it) } ?: Result.Failure(ApplicationError.NotFound)
    }

    /**
     * Saves [alias] as the user's own title and issue number for the comic [issueId], to sort and search their copies by
     * (FEAT-48); an empty one takes it off. Only for a comic they have a copy of. A part blank or the same as the
     * catalog's isn't kept. The copies' containers may be in a new order, so an unnamed one names itself again.
     */
    suspend fun saveAlias(
        userId: UUID,
        issueId: Long,
        alias: ComicBookAlias,
    ): Result<ComicBookAlias> {
        val copies = store.copiesOf(userId, issueId)
        val comic = copies.firstNotNullOfOrNull { it.comicBook } ?: return Result.Failure(ApplicationError.NotFound)
        alias.problem?.let { return Result.Failure(ApplicationError.InvalidInput(it)) }
        val saved = alias.trimmed(comic)
        store.saveAlias(userId, issueId, saved)
        copies.forEach { containerContents?.entryChanged(UUID.fromString(it.id.value)) }
        return Result.Success(saved)
    }

    private companion object {
        const val MAX_SCANS_PER_DAY = 2_000
    }
}
