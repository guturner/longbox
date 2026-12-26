package com.guturner.longbox.server

import com.guturner.longbox.domain.collecting.constants.CatalogLookupAction
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookAlias
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogSearchRepository
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.crediting.entities.ComicBookCreator
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.pulling.entities.PullList
import com.guturner.longbox.domain.pulling.entities.PullListChange
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.PullListMark
import com.guturner.longbox.domain.pulling.entities.key
import com.guturner.longbox.domain.scanning.repositories.ComicBookBarcodeRepository
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.BoxContents
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.ComicBookDivider
import com.guturner.longbox.domain.sorting.entities.ComicBookDividerDraft
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.entities.ShelfLayout
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort
import com.guturner.longbox.server.collecting.events.ComicBookCollectionEntryEvent
import com.guturner.longbox.server.collecting.events.EntryEventPublisher
import com.guturner.longbox.server.collecting.ports.BarcodeLink
import com.guturner.longbox.server.collecting.ports.ComicBookCollectionStore
import com.guturner.longbox.server.collecting.ports.EntryMoveResult
import com.guturner.longbox.server.collecting.ports.QueuedScan
import com.guturner.longbox.server.pulling.ports.PullListStore
import com.guturner.longbox.server.session.entities.AppUser
import com.guturner.longbox.server.session.entities.GoogleIdentityVerifier
import com.guturner.longbox.server.session.entities.VerifiedGoogleUser
import com.guturner.longbox.server.session.ports.AuthStore
import com.guturner.longbox.server.session.ports.StoredToken
import com.guturner.longbox.server.session.ports.TokenKind
import com.guturner.longbox.server.sorting.events.ContainerEvent
import com.guturner.longbox.server.sorting.events.ContainerEventPublisher
import com.guturner.longbox.server.sorting.ports.ContainerStore
import com.guturner.longbox.server.sorting.ports.DividerChange
import com.guturner.longbox.server.tagging.ports.SaveArcResult
import com.guturner.longbox.server.tagging.ports.SavedCatalogArc
import com.guturner.longbox.server.tagging.ports.UserStoryArcStore
import java.time.Instant
import java.time.LocalDate
import java.util.Base64
import java.util.UUID

/*
 * Shared test doubles for the server. Stores are in-memory and scoped by user, like the JDBC
 * stores' `where user_id = ?`, so tests catch a service passing the wrong user through. Every
 * write is recorded; set an error field to make the next call fail.
 */

/**
 * The collection store: per-user entries for the service, and the scan queue for the consumer.
 * [queue] is what claimNextDue hands out, in order; every outcome written back is recorded.
 */
class MockComicBookCollectionStore : ComicBookCollectionStore {
    data class Insert(
        val userId: UUID,
        val code: String,
        val addedAt: Instant,
        val clientMutationId: String?,
    )
    data class Resolved(
        val entryId: UUID,
        val issueId: Long,
        val ownedCoverName: String?,
        val linkedByHand: Boolean = false,
    )
    data class NotFound(
        val entryId: UUID,
        val retryAt: Instant,
    )
    data class Rescheduled(
        val entryId: UUID,
        val retryAt: Instant,
        val countAttempt: Boolean,
    )

    val rows = mutableMapOf<UUID, ComicBookCollectionEntry>()
    private val owners = mutableMapOf<UUID, UUID>()
    private val idsByUserAndCode = mutableMapOf<Pair<UUID, String>, UUID>()

    val inserts = mutableListOf<Insert>()
    var scansToday = 0
    val countTodaySince = mutableListOf<Instant>()

    /** Simulates the row vanishing between insert and read-back (e.g. a concurrent delete). */
    var loseRowsAfterInsert = false

    val queue = ArrayDeque<QueuedScan>()
    var queuePolls = 0

    /** Number of upcoming claimNextDue calls that throw, as a dropped DB connection would. */
    var failingPolls = 0
    val resolved = mutableListOf<Resolved>()
    val notFound = mutableListOf<NotFound>()

    /** Barcode links by (user, code), as the account made them by hand (FIX-93). */
    val barcodeLinks = mutableMapOf<Pair<UUID, String>, BarcodeLink>()

    val rescheduled = mutableListOf<Rescheduled>()

    /** The aliases saved, by (user, issue), as the account set them (FEAT-48). */
    val aliases = mutableMapOf<Pair<UUID, Long>, ComicBookAlias>()

    /** Force an entry into LOOKUP_FAILED state so rescan behaviour can be tested. */
    fun setLookupFailed(id: UUID) {
        rows[id] = rows[id]!!.copy(state = ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED)
    }

    override suspend fun insertPending(
        userId: UUID,
        code: String,
        addedAt: Instant,
        clientMutationId: String?,
        mergeSameCode: Boolean,
    ): Pair<UUID, Boolean> {
        inserts += Insert(userId, code, addedAt, clientMutationId)
        val existingId = idsByUserAndCode[userId to code]?.takeIf { mergeSameCode }
        if (existingId != null) {
            val entry = rows[existingId]!!
            if (entry.state == ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED) {
                // Mirror the production behaviour: reset to PENDING so the caller wakes the consumer.
                rows[existingId] = entry.copy(state = ComicBookCollectionEntryLifecycleState.PENDING)
                return existingId to false
            }
            rows[existingId] = entry.copy(copyCount = entry.copyCount + 1)
            return existingId to true
        }
        val id = UUID.randomUUID()
        rows[id] = Fixtures.comicBookCollectionEntry(id, code, addedAt = addedAt)
        owners[id] = userId
        idsByUserAndCode[userId to code] = id
        return id to false
    }

    override suspend fun find(
        userId: UUID,
        entryId: UUID,
    ): ComicBookCollectionEntry? = if (loseRowsAfterInsert || owners[entryId] != userId) null else rows[entryId]
    override suspend fun delete(
        userId: UUID,
        entryId: UUID,
    ): Boolean {
        if (owners[entryId] != userId) return false
        owners.remove(entryId)
        return rows.remove(entryId) != null
    }
    override suspend fun list(userId: UUID): List<ComicBookCollectionEntry> = rows.filterKeys { owners[it] == userId }.values.map { it.withAlias(userId) }

    /** [this] copy with the alias its owner saved for its issue, as the real store joins it (FEAT-48). */
    private fun ComicBookCollectionEntry.withAlias(userId: UUID) = comicBook?.let { aliases[userId to it.id.value] }?.let { copy(alias = it) } ?: this

    override suspend fun collectedComicBooks(): List<ComicBook> = rows.values.mapNotNull { it.comicBook }.distinctBy { it.id }
    override suspend fun countToday(
        userId: UUID,
        since: Instant,
    ): Int {
        countTodaySince += since
        return scansToday
    }
    override suspend fun ping(): Boolean = true

    override suspend fun claimNextDue(
        now: Instant,
        maxNotFoundRetries: Int,
    ): QueuedScan? {
        queuePolls++
        if (failingPolls > 0) {
            failingPolls--
            error("connection reset")
        }
        return queue.removeFirstOrNull()
    }
    override suspend fun markResolved(
        entryId: UUID,
        issueId: Long,
        ownedCoverName: String?,
        linkedByHand: Boolean,
    ) {
        resolved += Resolved(entryId, issueId, ownedCoverName, linkedByHand)
    }

    override suspend fun barcodeLink(
        userId: UUID,
        code: String,
    ): BarcodeLink? = barcodeLinks[userId to code]

    /** Links the entry's code and files the user's unmatched or hand-linked copies with it, as the real store does. */
    override suspend fun linkByHand(
        userId: UUID,
        entryId: UUID,
        issueId: Long,
        ownedCoverName: String?,
        everyCopy: Boolean,
    ): List<UUID>? {
        if (owners[entryId] != userId) return null
        val code = rows.getValue(entryId).scannedBarcode
        if (everyCopy) barcodeLinks[userId to code] = BarcodeLink(issueId, ownedCoverName)
        val filed = if (!everyCopy) {
            setOf(entryId)
        } else {
            rows.filter { (id, row) -> owners[id] == userId && row.scannedBarcode == code && (row.comicBook == null || row.isLinkedByHand) }.keys
        }
        filed.forEach { id ->
            resolved += Resolved(id, issueId, ownedCoverName, linkedByHand = true)
            rows[id] = rows.getValue(id).copy(
                state = ComicBookCollectionEntryLifecycleState.IN_STACK,
                ownedCoverName = ownedCoverName,
                isLinkedByHand = true,
            )
        }
        return filed.toList()
    }

    override suspend fun unlinkByHand(
        userId: UUID,
        entryId: UUID,
        everyCopy: Boolean,
    ): List<UUID>? {
        if (owners[entryId] != userId) return null
        val code = rows.getValue(entryId).scannedBarcode
        if (everyCopy) barcodeLinks.remove(userId to code)
        val requeued = rows.filter { (id, row) ->
            owners[id] == userId && row.scannedBarcode == code && row.isLinkedByHand && (everyCopy || id == entryId)
        }.keys
        requeued.forEach { id ->
            rows[id] = rows.getValue(id).copy(
                state = ComicBookCollectionEntryLifecycleState.PENDING,
                comicBook = null,
                ownedCoverName = null,
                isLinkedByHand = false,
            )
        }
        return requeued.toList()
    }

    /** (entry, action) for every lookup controlled (FEAT-52), whether or not it was still waiting. */
    val lookupActions = mutableListOf<Pair<UUID, CatalogLookupAction>>()

    override suspend fun controlLookup(
        userId: UUID,
        entryId: UUID,
        action: CatalogLookupAction,
    ): Boolean {
        lookupActions += entryId to action
        val row = rows[entryId]?.takeIf { owners[entryId] == userId && it.state == ComicBookCollectionEntryLifecycleState.PENDING } ?: return false
        rows[entryId] = when (action) {
            CatalogLookupAction.PAUSE -> row.copy(isLookupPaused = true)
            CatalogLookupAction.RESUME -> row.copy(isLookupPaused = false)
            CatalogLookupAction.STOP -> row.copy(isLookupPaused = false, state = ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED)
        }
        return true
    }

    /** The user's copies of [issueId], with the alias saved for it, as the real store joins it. */
    override suspend fun copiesOf(
        userId: UUID,
        issueId: Long,
    ): List<ComicBookCollectionEntry> = rows.filter { (id, row) -> owners[id] == userId && row.comicBook?.id?.value == issueId }
        .values.map { it.withAlias(userId) }

    override suspend fun saveAlias(
        userId: UUID,
        issueId: Long,
        alias: ComicBookAlias,
    ) {
        if (alias.isEmpty) aliases.remove(userId to issueId) else aliases[userId to issueId] = alias
    }

    override suspend fun markNotFound(
        entryId: UUID,
        retryAt: Instant,
    ) {
        notFound += NotFound(entryId, retryAt)
    }
    override suspend fun reschedule(
        entryId: UUID,
        retryAt: Instant,
        countAttempt: Boolean,
    ) {
        rescheduled += Rescheduled(entryId, retryAt, countAttempt)
    }
}

/**
 * The container store, scoped by user. Moving an entry into a box makes it IN_BOX and into a stack
 * IN_STACK, as the JDBC store does — except a scan still waiting on the catalog, which keeps its
 * PENDING or LOOKUP_FAILED status. Set [writeFailure] to make every write throw, as a database
 * error would.
 */
class MockContainerStore : ContainerStore {
    val containers = mutableMapOf<UUID, Container>()
    private val owners = mutableMapOf<UUID, UUID>()
    val entries = mutableMapOf<UUID, ComicBookCollectionEntry>()

    /** (userId, entryId, containerId) for every moveEntry call, including ones that find nothing. */
    val moves = mutableListOf<Triple<UUID, UUID, UUID>>()

    /** (userId, entryId) for every moveEntryToOverflow call. */
    val overflows = mutableListOf<Pair<UUID, UUID>>()
    val reorders = mutableListOf<List<UUID>>()

    /** The slots of every updateLayout call that reached the store. */
    val layouts = mutableListOf<List<UUID?>>()
    var writeFailure: RuntimeException? = null

    /** When true, moving or unsorting an unknown entry treats it as an unsorted stack entry; when false, it's not found. */
    var createMissingEntries = true

    /** Adds a container owned by [userId], as if created earlier; by default it takes the next shelf slot. */
    fun givenContainer(
        userId: UUID,
        name: String = "Container",
        kind: ContainerKind = ContainerKind.STACK,
        label: ContainerLabel? = null,
        sortOrder: Int = owners.values.count { it == userId } + 1,
    ): Container {
        val id = UUID.randomUUID()
        val container = Container(ContainerId(id.toString()), name, kind, entryCount = 0, createdAtEpochMillis = 0, label = label, sortOrder = sortOrder)
        containers[id] = container
        owners[id] = userId
        return container
    }

    /** Files [count] comics in [container], e.g. to fill a box to its limit. */
    fun givenEntriesIn(
        container: Container,
        count: Int,
    ) = repeat(count) {
        val id = UUID.randomUUID()
        entries[id] = Fixtures.comicBookCollectionEntry(id, state = ComicBookCollectionEntryLifecycleState.IN_BOX)
            .copy(containerId = container.id, containerName = container.name)
    }

    override suspend fun list(userId: UUID): List<Container> = containers.filterKeys { owners[it] == userId }.values.toList()

    override suspend fun find(
        userId: UUID,
        containerId: UUID,
    ): Container? = owned(userId, containerId)

    override suspend fun insert(
        userId: UUID,
        containerId: UUID,
        name: String,
        kind: ContainerKind,
        autoNamed: Boolean,
    ): Container {
        writeFailure?.let { throw it }
        val container = Container(ContainerId(containerId.toString()), name, kind, entryCount = 0, createdAtEpochMillis = 0, isAutoNamed = autoNamed)
        containers[containerId] = container
        owners[containerId] = userId
        return container
    }

    override suspend fun rename(
        userId: UUID,
        containerId: UUID,
        newName: String,
        autoNamed: Boolean,
    ): Container? = update(userId, containerId) { it.copy(name = newName, isAutoNamed = autoNamed) }

    override suspend fun updateLabel(
        userId: UUID,
        containerId: UUID,
        label: ContainerLabel?,
    ): Container? = update(userId, containerId) { it.copy(label = label) }

    override suspend fun reorder(
        userId: UUID,
        containerIds: List<UUID>,
    ) {
        writeFailure?.let { throw it }
        reorders += containerIds
        containerIds.forEachIndexed { index, id ->
            if (owners[id] == userId) containers[id] = containers.getValue(id).copy(sortOrder = index + 1)
        }
    }

    override suspend fun updateLayout(
        userId: UUID,
        slots: List<UUID?>,
        onlyIfUnarranged: Boolean,
    ): List<Container> {
        writeFailure?.let { throw it }
        layouts += slots
        val current = containers.filterKeys { owners[it] == userId }.map { (id, c) -> id to c.sortOrder }
        if (onlyIfUnarranged && !ShelfLayout.isInCreationOrder(current)) return list(userId)
        ShelfLayout.assign(current, slots).forEach { (id, slot) -> containers[id] = containers.getValue(id).copy(sortOrder = slot) }
        return list(userId).sortedBy { it.sortOrder }
    }

    override suspend fun updateEntrySort(
        userId: UUID,
        containerId: UUID,
        sort: ComicBookCollectionSortSpec,
    ): Container? = update(userId, containerId) { it.copy(entrySort = sort) }

    /** The order each user chose for their whole library (FIX-99). */
    val librarySorts = mutableMapOf<UUID, ComicBookCollectionSortSpec>()

    /** Reading the library's order fails, while the containers still read. */
    var librarySortFailure: RuntimeException? = null

    override suspend fun librarySort(userId: UUID): ComicBookCollectionSortSpec {
        librarySortFailure?.let { throw it }
        return librarySorts[userId] ?: ComicBookCollectionSortSpec()
    }

    override suspend fun saveLibrarySort(
        userId: UUID,
        sort: ComicBookCollectionSortSpec,
    ) {
        writeFailure?.let { throw it }
        if (sort.levels.isEmpty()) librarySorts.remove(userId) else librarySorts[userId] = sort
    }

    override suspend fun delete(
        userId: UUID,
        containerId: UUID,
    ): Boolean {
        if (owners[containerId] != userId) return false
        owners.remove(containerId)
        return containers.remove(containerId) != null
    }

    override suspend fun moveEntry(
        userId: UUID,
        entryId: UUID,
        containerId: UUID,
    ): EntryMoveResult {
        moves += Triple(userId, entryId, containerId)
        val container = find(userId, containerId) ?: return EntryMoveResult.NotFound
        // Its dividers take room too (FEAT-47).
        val capacity = container.capacity
        if (capacity != null && entries.count { (id, e) -> id != entryId && e.containerId == container.id } >= capacity) {
            return EntryMoveResult.ContainerFull(container.name, capacity)
        }
        val entry = entryOrNull(entryId) ?: return EntryMoveResult.NotFound
        return EntryMoveResult.Moved(file(entryId, entry, container))
    }

    override suspend fun moveEntryToOverflow(
        userId: UUID,
        entryId: UUID,
    ): ComicBookCollectionEntry? {
        overflows += userId to entryId
        val entry = entryOrNull(entryId) ?: return null
        val overflow = list(userId).firstOrNull { it.kind == ContainerKind.LONG_BOX && it.name == "Overflow" }
            ?: givenContainer(userId, "Overflow", ContainerKind.LONG_BOX)
        return file(entryId, entry, overflow)
    }

    private fun file(
        entryId: UUID,
        entry: ComicBookCollectionEntry,
        container: Container,
    ): ComicBookCollectionEntry {
        val state = when {
            entry.state.isAwaitingLookup() -> entry.state
            container.kind == ContainerKind.STACK -> ComicBookCollectionEntryLifecycleState.IN_STACK
            else -> ComicBookCollectionEntryLifecycleState.IN_BOX
        }
        val updated = entry.copy(state = state, containerId = container.id, containerName = container.name)
        entries[entryId] = updated
        return updated
    }

    override suspend fun removeFromContainer(
        userId: UUID,
        entryId: UUID,
    ): ComicBookCollectionEntry? {
        val entry = entryOrNull(entryId) ?: return null
        val state = if (entry.state.isAwaitingLookup()) entry.state else ComicBookCollectionEntryLifecycleState.IN_STACK
        val updated = entry.copy(state = state, containerId = null, containerName = null)
        entries[entryId] = updated
        return updated
    }

    /** Thrown by [containerOf], to check a failed lookup doesn't fail the change that asked. */
    var containerOfFailure: RuntimeException? = null

    override suspend fun containerOf(entryId: UUID): Pair<UUID, UUID>? {
        containerOfFailure?.let { throw it }
        val containerId = entries[entryId]?.containerId?.let { UUID.fromString(it.value) } ?: return null
        return owners[containerId]?.let { it to containerId }
    }

    /** Every fitDividers call: (userId, containerId). */
    val fits = mutableListOf<Pair<UUID, UUID>>()

    override suspend fun insertDivider(
        userId: UUID,
        containerId: UUID,
        dividerId: UUID,
        draft: ComicBookDividerDraft,
        position: Int,
    ): DividerChange {
        writeFailure?.let { throw it }
        val container = owned(userId, containerId) ?: return DividerChange.NotFound
        val boxCapacity = container.kind.capacity ?: return DividerChange.NotABox
        if (comicsIn(container) + container.dividers.size >= boxCapacity) return DividerChange.Full(container.name, checkNotNull(container.capacity))
        val divider = ComicBookDivider(ComicBookDividerId(dividerId.toString()), draft.title, draft.color, position)
        return fitted(container, container.dividers + divider, divider.id)
    }

    override suspend fun updateDivider(
        userId: UUID,
        containerId: UUID,
        dividerId: UUID,
        draft: ComicBookDividerDraft,
    ): DividerChange {
        val container = owned(userId, containerId) ?: return DividerChange.NotFound
        val id = ComicBookDividerId(dividerId.toString())
        if (container.dividers.none { it.id == id }) return DividerChange.NotFound
        return fitted(container, container.dividers.map { if (it.id == id) it.copy(title = draft.title, color = draft.color) else it })
    }

    override suspend fun moveDivider(
        userId: UUID,
        containerId: UUID,
        dividerId: UUID,
        position: Int,
    ): DividerChange {
        val container = owned(userId, containerId) ?: return DividerChange.NotFound
        val id = ComicBookDividerId(dividerId.toString())
        if (container.dividers.none { it.id == id }) return DividerChange.NotFound
        return fitted(container, container.dividers.map { if (it.id == id) it.copy(position = position) else it }, id)
    }

    override suspend fun deleteDivider(
        userId: UUID,
        containerId: UUID,
        dividerId: UUID,
    ): DividerChange {
        val container = owned(userId, containerId) ?: return DividerChange.NotFound
        val id = ComicBookDividerId(dividerId.toString())
        if (container.dividers.none { it.id == id }) return DividerChange.NotFound
        return fitted(container, container.dividers.filterNot { it.id == id })
    }

    override suspend fun fitDividers(
        userId: UUID,
        containerId: UUID,
    ) {
        writeFailure?.let { throw it }
        fits += userId to containerId
        owned(userId, containerId)?.let { fitted(it, it.dividers) }
    }

    private fun comicsIn(container: Container) = entries.values.count { it.containerId == container.id }

    /** Saves [dividers] fitted to the box, as the JDBC store does, and answers the box. */
    private fun fitted(
        container: Container,
        dividers: List<ComicBookDivider>,
        placed: ComicBookDividerId? = null,
    ): DividerChange {
        val updated = container.copy(dividers = BoxContents.fit(dividers, comicsIn(container), placed).sortedBy { it.position })
        containers[UUID.fromString(container.id.value)] = updated
        return DividerChange.Changed(updated)
    }

    private fun ComicBookCollectionEntryLifecycleState.isAwaitingLookup() =
        this == ComicBookCollectionEntryLifecycleState.PENDING || this == ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED

    private fun entryOrNull(entryId: UUID): ComicBookCollectionEntry? = entries[entryId]
        ?: if (createMissingEntries) Fixtures.comicBookCollectionEntry(entryId, state = ComicBookCollectionEntryLifecycleState.IN_STACK) else null

    private fun owned(
        userId: UUID,
        containerId: UUID,
    ): Container? = containers[containerId]?.takeIf { owners[containerId] == userId }

    private fun update(
        userId: UUID,
        containerId: UUID,
        change: (Container) -> Container,
    ): Container? {
        writeFailure?.let { throw it }
        val existing = owned(userId, containerId) ?: return null
        return change(existing).also { containers[containerId] = it }
    }
}

/** Metron lookups by full barcode. Unlisted barcodes aren't in the catalog yet; [throwingFor] simulates a client bug. */
class MockComicBookBarcodeRepository : ComicBookBarcodeRepository {
    val responses = mutableMapOf<String, Result<ComicBook?>>()
    val throwingFor = mutableSetOf<String>()
    val requested = mutableListOf<String>()

    override suspend fun findComicBookByBarcode(barcode: String): Result<ComicBook?> {
        requested += barcode
        if (barcode in throwingFor) error("unexpected response shape")
        return responses[barcode] ?: Result.Success(null)
    }
}

/**
 * Users and hashed tokens in memory. [markUsed] is atomic like the SQL `where used_at is null`,
 * so presenting a refresh token twice is detected the same way.
 */
class MockAuthStore : AuthStore {
    val users = mutableMapOf<String, AppUser>()

    /** Tokens by Base64 of their hash; the raw token never reaches the store. */
    val tokens = mutableMapOf<String, StoredToken>()
    val revokedFamilies = mutableListOf<UUID>()

    fun tokenFor(hash: ByteArray): StoredToken? = tokens[key(hash)]

    override suspend fun upsertUser(
        googleSub: String,
        email: String,
        displayName: String?,
    ): AppUser {
        val user = users[googleSub]?.copy(email = email, displayName = displayName) ?: AppUser(UUID.randomUUID(), email, displayName)
        users[googleSub] = user
        return user
    }
    override suspend fun user(id: UUID): AppUser? = users.values.firstOrNull { it.id == id }
    override suspend fun insertToken(
        hash: ByteArray,
        userId: UUID,
        kind: TokenKind,
        familyId: UUID,
        expiresAt: Instant,
    ): Int {
        tokens[key(hash)] = StoredToken(userId, kind, familyId, expiresAt, usedAt = null, revokedAt = null)
        return 1
    }

    /** Revoked once anything in its family is, as [com.guturner.longbox.server.session.persistence.JdbcAuthStore] has it. */
    override suspend fun findToken(hash: ByteArray): StoredToken? = tokens[key(hash)]?.let { token ->
        token.copy(revokedAt = token.revokedAt ?: tokens.values.filter { it.familyId == token.familyId }.mapNotNull { it.revokedAt }.minOrNull())
    }
    override suspend fun markUsed(
        hash: ByteArray,
        now: Instant,
    ): Boolean {
        val token = tokens[key(hash)] ?: return false
        if (token.usedAt != null) return false
        tokens[key(hash)] = token.copy(usedAt = now)
        return true
    }
    override suspend fun revokeFamily(
        familyId: UUID,
        now: Instant,
    ): Int {
        revokedFamilies += familyId
        var count = 0
        tokens.replaceAll { _, token ->
            if (token.familyId == familyId && token.revokedAt == null) {
                count++
                token.copy(revokedAt = now)
            } else {
                token
            }
        }
        return count
    }
    override suspend fun deleteExpired(now: Instant): Int {
        val expired = tokens.filterValues { it.expiresAt.isBefore(now) }.keys
        expired.forEach(tokens::remove)
        return expired.size
    }

    private fun key(hash: ByteArray) = Base64.getEncoder().encodeToString(hash)
}

/** Google sign-in without calling Google: only ID tokens listed in [identities] verify. */
class MockGoogleIdentityVerifier : GoogleIdentityVerifier {
    val identities = mutableMapOf<String, VerifiedGoogleUser>()
    val verified = mutableListOf<String>()

    override suspend fun verify(idToken: String): VerifiedGoogleUser? {
        verified += idToken
        return identities[idToken]
    }
}

/** Catalog lookups by id and by week. Unknown ids are NotFound; set [error] to make every lookup fail. */
class MockComicBookCatalogRepository : ComicBookCatalogRepository {
    val comicBooks = mutableListOf<ComicBook>()
    val creators = mutableListOf<ComicBookCreator>()
    val storyArcs = mutableListOf<StoryArc>()

    /** Every week's releases. */
    var releases = emptyList<ComicBook>()
    val requestedRanges = mutableListOf<Pair<CalendarDate, CalendarDate>>()
    val requestedPublishers = mutableListOf<Set<String>>()
    var error: ApplicationError? = null

    override suspend fun findComicBookById(id: ComicBookId): Result<ComicBook> = find { comicBooks.firstOrNull { it.id == id } }
    override suspend fun findComicBookCreatorById(id: ComicBookCreatorId): Result<ComicBookCreator> = find { creators.firstOrNull { it.id == id } }
    override suspend fun findStoryArcById(id: StoryArcId): Result<StoryArc> = find { storyArcs.firstOrNull { it.id == id } }
    override suspend fun findComicBookReleasesInRange(
        from: CalendarDate,
        to: CalendarDate,
        publisherNames: Set<String>,
    ): Result<List<ComicBook>> {
        requestedRanges += from to to
        requestedPublishers += publisherNames
        return error?.let { Result.Failure(it) } ?: Result.Success(releases)
    }

    private fun <T : Any> find(lookUp: () -> T?): Result<T> {
        error?.let { return Result.Failure(it) }
        return lookUp()?.let { Result.Success(it) } ?: Result.Failure(ApplicationError.NotFound)
    }
}

/** Catalog search over in-memory lists, matching names case-insensitively. Set [error] to make every search fail. */
class MockComicBookCatalogSearchRepository : ComicBookCatalogSearchRepository {
    val publishers = mutableListOf<ComicBookPublisher>()
    val series = mutableListOf<ComicBookSeriesSummary>()
    val publisherQueries = mutableListOf<String>()
    val seriesQueries = mutableListOf<Pair<String, PublisherId?>>()
    val storyArcs = mutableListOf<StoryArcRef>()
    val storyArcQueries = mutableListOf<String>()
    var error: ApplicationError? = null

    override suspend fun searchPublishers(query: String): Result<List<ComicBookPublisher>> {
        publisherQueries += query
        return error?.let { Result.Failure(it) } ?: Result.Success(publishers.filter { it.name.contains(query, ignoreCase = true) })
    }

    override suspend fun searchSeries(
        query: String,
        publisherId: PublisherId?,
    ): Result<List<ComicBookSeriesSummary>> {
        seriesQueries += query to publisherId
        return error?.let { Result.Failure(it) } ?: Result.Success(
            series.filter { it.displayName.contains(query, ignoreCase = true) && (publisherId == null || it.publisher.id == publisherId) },
        )
    }

    /** Issues to link a scan to by hand, by (series, number) (FIX-93). */
    val issues = mutableMapOf<Pair<ComicBookSeriesId, String>, List<ComicBook>>()
    val issueQueries = mutableListOf<Pair<ComicBookSeriesId, String>>()

    override suspend fun searchIssues(
        seriesId: ComicBookSeriesId,
        issueNumber: String,
    ): Result<List<ComicBook>> {
        issueQueries += seriesId to issueNumber
        return error?.let { Result.Failure(it) } ?: Result.Success(issues[seriesId to issueNumber].orEmpty())
    }

    /** Issues the catalog lists under a barcode (FIX-101). */
    val issuesByBarcode = mutableMapOf<String, List<ComicBook>>()
    val barcodeQueries = mutableListOf<String>()

    override suspend fun searchIssuesByBarcode(barcode: String): Result<List<ComicBook>> {
        barcodeQueries += barcode
        return error?.let { Result.Failure(it) } ?: Result.Success(issuesByBarcode[barcode].orEmpty())
    }

    override suspend fun searchStoryArcs(query: String): Result<List<StoryArcRef>> {
        storyArcQueries += query
        return error?.let { Result.Failure(it) } ?: Result.Success(storyArcs.filter { it.name.contains(query, ignoreCase = true) })
    }
}

/**
 * The arcs lists in memory, with the database's rules: one copy of a Metron arc, one name per arc of your own, and
 * catalog arcs taken off a list stay off it (FEAT-46).
 */
class MockUserStoryArcStore : UserStoryArcStore {
    private val arcs = mutableMapOf<UUID, Pair<UUID, UserStoryArc>>()

    /** (userId, catalog arc) for every catalog arc a user took off their list. */
    val dismissed = mutableSetOf<Pair<UUID, StoryArcId>>()

    /** Every call to [addCatalogArcs]: the user, and the arcs it was given. */
    val addedCatalogArcs = mutableListOf<Pair<UUID, List<StoryArcRef>>>()

    /** (arcId, entryId) for every comic an arc is attached to. */
    val attached = mutableSetOf<Pair<UUID, UUID>>()

    /** Entries each user has, so attaching skips other people's comics. */
    val entriesOf = mutableMapOf<UUID, MutableSet<UUID>>()
    var failure: RuntimeException? = null

    override suspend fun list(userId: UUID): List<UserStoryArc> {
        failure?.let { throw it }
        return arcs.values.filter { it.first == userId }.map { it.second }.sortedBy { it.name.lowercase() }
    }

    override suspend fun insert(
        userId: UUID,
        arcId: UUID,
        draft: UserStoryArcDraft,
    ): SaveArcResult {
        failure?.let { throw it }
        if (clashes(userId, arcId, draft)) return SaveArcResult.Clash
        draft.catalogId?.let { dismissed -= userId to it }
        return save(userId, arcId, draft)
    }

    override suspend fun update(
        userId: UUID,
        arcId: UUID,
        draft: UserStoryArcDraft,
    ): SaveArcResult {
        if (arcs[arcId]?.first != userId) return SaveArcResult.NotFound
        if (clashes(userId, arcId, draft)) return SaveArcResult.Clash
        return save(userId, arcId, draft)
    }

    override suspend fun delete(
        userId: UUID,
        arcId: UUID,
    ): Boolean {
        if (arcs[arcId]?.first != userId) return false
        arcs.remove(arcId)?.second?.catalogId?.let { dismissed += userId to it }
        attached.removeAll { it.first == arcId }
        return true
    }

    override suspend fun addCatalogArcs(
        userId: UUID,
        arcs: Collection<StoryArcRef>,
    ): Int {
        failure?.let { throw it }
        addedCatalogArcs += userId to arcs.toList()
        val onList = this.arcs.values.filter { it.first == userId }.mapNotNull { it.second.catalogId }.toSet()
        val adding = arcs.distinctBy { it.id }.filter { it.id !in onList && (userId to it.id) !in dismissed }
        adding.forEach { save(userId, UUID.randomUUID(), UserStoryArcDraft(it.name, catalogId = it.id)) }
        return adding.size
    }

    override suspend fun attach(
        userId: UUID,
        arcId: UUID,
        entryIds: List<UUID>,
    ): Boolean {
        if (arcs[arcId]?.first != userId) return false
        attached += entryIds.filter { it in entriesOf[userId].orEmpty() }.map { arcId to it }
        return true
    }

    override suspend fun detach(
        userId: UUID,
        arcId: UUID,
        entryId: UUID,
    ): Boolean {
        if (arcs[arcId]?.first != userId) return false
        attached -= arcId to entryId
        return true
    }

    override suspend fun catalogArcsOutside(source: IntegrationId): List<SavedCatalogArc> =
        arcs.mapNotNull { (arcId, owned) -> owned.second.catalogId?.takeIf { it.source != source }?.let { SavedCatalogArc(arcId, owned.second.name, it) } }

    /** The order each user chose for their list (FIX-98). */
    val sorts = mutableMapOf<UUID, UserStoryArcSort>()

    /** Reading the sort fails, while the list still reads. */
    var sortFailure: RuntimeException? = null

    override suspend fun sort(userId: UUID): UserStoryArcSort? {
        (failure ?: sortFailure)?.let { throw it }
        return sorts[userId]
    }

    override suspend fun saveSort(
        userId: UUID,
        sort: UserStoryArcSort,
    ) {
        failure?.let { throw it }
        sorts[userId] = sort
    }

    override suspend fun relink(
        arcId: UUID,
        catalogId: StoryArcId,
    ): Boolean {
        val (userId, arc) = arcs[arcId] ?: return false
        if (arcs.values.any { it.first == userId && it.second.catalogId == catalogId }) return false
        arcs[arcId] = userId to arc.copy(catalogId = catalogId)
        return true
    }

    private fun clashes(
        userId: UUID,
        arcId: UUID,
        draft: UserStoryArcDraft,
    ) = arcs.filterKeys { it != arcId }.values.filter { it.first == userId }.map { it.second }.any { other ->
        if (draft.catalogId != null) other.catalogId == draft.catalogId else other.catalogId == null && other.name.equals(draft.name, ignoreCase = true)
    }

    private fun save(
        userId: UUID,
        arcId: UUID,
        draft: UserStoryArcDraft,
    ): SaveArcResult {
        val arc = UserStoryArc(UserStoryArcId(arcId.toString()), draft.name, draft.description, draft.imageUrl, draft.color, draft.catalogId, draft.alias)
        arcs[arcId] = userId to arc
        return SaveArcResult.Saved(arc)
    }
}

/** Keeps every collection entry event it is given. */
class RecordingEventPublisher : EntryEventPublisher {
    val recorded = mutableListOf<ComicBookCollectionEntryEvent>()
    override suspend fun publish(event: ComicBookCollectionEntryEvent) {
        recorded += event
    }
}

/** Keeps every container event it is given. */
class RecordingContainerEventPublisher : ContainerEventPublisher {
    val recorded = mutableListOf<ContainerEvent>()
    override suspend fun publish(event: ContainerEvent) {
        recorded += event
    }
}

/** A pull list kept in memory with the same rules as the database: one entry per key, marks pruned by week. */
class MockPullListStore : PullListStore {
    private val entries = mutableMapOf<UUID, LinkedHashMap<String, PullListEntry>>()
    private val marks = mutableMapOf<UUID, MutableSet<PullListMark>>()
    val applied = mutableListOf<Pair<List<PullListChange>, LocalDate>>()
    var failure: Exception? = null

    override suspend fun load(userId: UUID): PullList {
        failure?.let { throw it }
        return PullList(
            entries = entries[userId].orEmpty().values.toList(),
            marks = marks[userId].orEmpty().sortedWith(compareBy({ it.weekStart }, { it.comicBookId.value }, { it.kind })),
        )
    }

    override suspend fun apply(
        userId: UUID,
        changes: List<PullListChange>,
        keepMarksFrom: LocalDate,
    ): PullList {
        failure?.let { throw it }
        applied += changes to keepMarksFrom
        val userEntries = entries.getOrPut(userId) { LinkedHashMap() }
        val userMarks = marks.getOrPut(userId) { mutableSetOf() }
        for (change in changes) {
            when (change) {
                is PullListChange.AddEntry -> userEntries[change.entry.key] = change.entry
                is PullListChange.RemoveEntry -> userEntries.remove(change.entry.key)
                is PullListChange.Mark -> if (change.marked) userMarks += change.mark else userMarks -= change.mark
            }
        }
        val cutoff = CalendarDate(keepMarksFrom.year, keepMarksFrom.monthValue, keepMarksFrom.dayOfMonth)
        userMarks.removeAll { it.weekStart < cutoff }
        return load(userId)
    }
}
