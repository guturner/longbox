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
import com.guturner.longbox.domain.sorting.entities.OverflowBox
import com.guturner.longbox.domain.sorting.entities.ShelfLayout
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.domain.tagging.entities.UserStoryArcRef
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
 * Shared fakes for the server: working in-memory versions, scoped by user like the JDBC stores' `where user_id = ?`, so
 * tests catch a service passing the wrong user through. Assert on what they hold afterwards, not on how they were
 * called. A store's fake is held to the real one's behavior by the contract both are tested against
 * (`*StoreContract`): change a rule there first. Set an error field to make the next call fail.
 */

/**
 * The collection store: per-user entries, kept by the rules [ComicBookCollectionStoreContract] holds both this and the
 * real one to. [FakeContainerStore] and [FakeUserStoryArcStore] share it, as the real stores share a database.
 *
 * The scan queue is the exception. When a scan is due is the database's rule alone (JdbcCollectionStoreTest), so here
 * [queue] is what claimNextDue hands out, in order, and every outcome written back is kept to look at.
 */
class FakeComicBookCollectionStore : ComicBookCollectionStore {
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

    /** What each scan did, by (user, client mutation id): the entry, and whether it added a copy. */
    private val scansByMutation = mutableMapOf<Pair<UUID, String>, Pair<UUID, Boolean>>()

    /** The catalog's cached issues; an entry filed under any other id gets [Fixtures.comicBook]. */
    val catalog = mutableMapOf<Long, ComicBook>()

    /** Barcode links by (user, code), as the account made them by hand (FIX-93). */
    val barcodeLinks = mutableMapOf<Pair<UUID, String>, BarcodeLink>()

    /** The aliases saved, by (user, issue), as the account set them (FEAT-48). */
    private val aliases = mutableMapOf<Pair<UUID, Long>, ComicBookAlias>()

    /** What the stores sharing the database join in: the container an entry is in, and the arcs attached to it. */
    internal var containerById: (ContainerId) -> Container? = { null }
    internal var arcsOn: (UUID) -> List<UserStoryArcRef> = { emptyList() }

    /** Simulates the row vanishing between insert and read-back (e.g. a concurrent delete). */
    var loseRowsAfterInsert = false

    val queue = ArrayDeque<QueuedScan>()
    var queuePolls = 0

    /** Number of upcoming claimNextDue calls that throw, as a dropped DB connection would. */
    var failingPolls = 0
    val resolved = mutableListOf<Resolved>()
    val notFound = mutableListOf<NotFound>()
    val rescheduled = mutableListOf<Rescheduled>()

    /** Adds [entry] to [userId]'s collection as it is, as if scanned and filed earlier; returns its id. */
    fun givenEntry(
        userId: UUID,
        entry: ComicBookCollectionEntry = Fixtures.comicBookCollectionEntry(UUID.randomUUID(), state = ComicBookCollectionEntryLifecycleState.IN_STACK),
    ): UUID {
        val id = UUID.fromString(entry.id.value)
        rows[id] = entry
        owners[id] = userId
        return id
    }

    internal fun ownerOf(entryId: UUID): UUID? = owners[entryId]

    override suspend fun insertPending(
        userId: UUID,
        code: String,
        addedAt: Instant,
        clientMutationId: String?,
        mergeSameCode: Boolean,
    ): Pair<UUID, Boolean> {
        clientMutationId?.let { scansByMutation[userId to it] }?.let { return it }
        val existingId = rows.keys.firstOrNull { mergeSameCode && owners[it] == userId && rows.getValue(it).scannedBarcode == code }
        if (existingId != null) {
            val entry = rows.getValue(existingId)
            val isRetry = entry.state == ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED
            rows[existingId] =
                if (isRetry) entry.copy(state = ComicBookCollectionEntryLifecycleState.PENDING) else entry.copy(copyCount = entry.copyCount + 1)
            clientMutationId?.let { scansByMutation[userId to it] = existingId to !isRetry }
            return existingId to !isRetry
        }
        val id = givenEntry(userId, Fixtures.comicBookCollectionEntry(UUID.randomUUID(), code, addedAt = addedAt))
        clientMutationId?.let { scansByMutation[userId to it] = id to false }
        return id to false
    }

    override suspend fun find(
        userId: UUID,
        entryId: UUID,
    ): ComicBookCollectionEntry? = if (loseRowsAfterInsert || owners[entryId] != userId) null else rows[entryId]?.joined(userId)

    override suspend fun delete(
        userId: UUID,
        entryId: UUID,
    ): Boolean {
        if (owners[entryId] != userId) return false
        owners.remove(entryId)
        scansByMutation.values.removeAll { (id, _) -> id == entryId }
        return rows.remove(entryId) != null
    }

    override suspend fun list(userId: UUID): List<ComicBookCollectionEntry> = rows.filterKeys { owners[it] == userId }
        .map { (id, row) -> row.joined(userId).copy(userStoryArcs = arcsOn(id)) }
        .sortedBy { it.addedAtEpochMillis }

    /** [this] copy with its container's name and the alias its owner saved for its issue (FEAT-48), as the real store joins them. */
    private fun ComicBookCollectionEntry.joined(userId: UUID) = copy(
        containerName = containerId?.let(containerById)?.name ?: containerName,
        alias = comicBook?.let { aliases[userId to it.id.value] } ?: ComicBookAlias.NONE,
    )

    override suspend fun collectedComicBooks(): List<ComicBook> = rows.values.mapNotNull { it.comicBook }.distinctBy { it.id }.sortedBy { it.id.value }

    override suspend fun countToday(
        userId: UUID,
        since: Instant,
    ): Int = rows.count { (id, row) -> owners[id] == userId && row.addedAtEpochMillis >= since.toEpochMilli() }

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
        rows.computeIfPresent(entryId) { _, row -> row.filed(issueId, ownedCoverName, linkedByHand) }
    }

    /** [this] copy filed as [issueId]: in its box if it's in one, else on a stack. */
    private fun ComicBookCollectionEntry.filed(
        issueId: Long,
        ownedCoverName: String?,
        linkedByHand: Boolean,
    ): ComicBookCollectionEntry {
        val isBoxed = containerId?.let(containerById)?.let { it.kind != ContainerKind.STACK } == true
        return copy(
            state = if (isBoxed) ComicBookCollectionEntryLifecycleState.IN_BOX else ComicBookCollectionEntryLifecycleState.IN_STACK,
            comicBook = catalog[issueId] ?: Fixtures.comicBook(issueId),
            ownedCoverName = ownedCoverName,
            isLinkedByHand = linkedByHand,
        )
    }

    override suspend fun barcodeLink(
        userId: UUID,
        code: String,
    ): BarcodeLink? = barcodeLinks[userId to code]

    override suspend fun linkByHand(
        userId: UUID,
        entryId: UUID,
        issueId: Long,
        ownedCoverName: String?,
        everyCopy: Boolean,
    ): List<UUID>? {
        if (owners[entryId] != userId) return null
        if (everyCopy) barcodeLinks[userId to rows.getValue(entryId).scannedBarcode] = BarcodeLink(issueId, ownedCoverName)
        // Copies the catalog matched itself are left alone.
        val filed = if (everyCopy) copiesWithTheCodeOf(entryId).filter { rows.getValue(it).run { comicBook == null || isLinkedByHand } } else listOf(entryId)
        filed.forEach { rows[it] = rows.getValue(it).filed(issueId, ownedCoverName, linkedByHand = true) }
        return filed
    }

    override suspend fun unlinkByHand(
        userId: UUID,
        entryId: UUID,
        everyCopy: Boolean,
    ): List<UUID>? {
        if (owners[entryId] != userId) return null
        if (everyCopy) barcodeLinks.remove(userId to rows.getValue(entryId).scannedBarcode)
        val requeued = copiesWithTheCodeOf(entryId).filter { rows.getValue(it).isLinkedByHand && (everyCopy || it == entryId) }
        requeued.forEach { id ->
            rows[id] = rows.getValue(id).copy(
                state = ComicBookCollectionEntryLifecycleState.PENDING,
                comicBook = null,
                ownedCoverName = null,
                isLinkedByHand = false,
            )
        }
        return requeued
    }

    private fun copiesWithTheCodeOf(entryId: UUID): List<UUID> {
        val code = rows.getValue(entryId).scannedBarcode
        return rows.keys.filter { owners[it] == owners[entryId] && rows.getValue(it).scannedBarcode == code }
    }

    override suspend fun controlLookup(
        userId: UUID,
        entryId: UUID,
        action: CatalogLookupAction,
    ): Boolean {
        val row = rows[entryId]?.takeIf { owners[entryId] == userId && it.state == ComicBookCollectionEntryLifecycleState.PENDING } ?: return false
        rows[entryId] = when (action) {
            CatalogLookupAction.PAUSE -> row.copy(isLookupPaused = true)
            CatalogLookupAction.RESUME -> row.copy(isLookupPaused = false)
            CatalogLookupAction.STOP -> row.copy(isLookupPaused = false, state = ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED)
        }
        return true
    }

    override suspend fun copiesOf(
        userId: UUID,
        issueId: Long,
    ): List<ComicBookCollectionEntry> = list(userId).filter { it.comicBook?.id?.value == issueId }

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
        rows.computeIfPresent(entryId) { _, row -> row.copy(state = ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED, isLookupPaused = false) }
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
 * The container store, scoped by user, filing the comics of [collection]. Kept by the rules [ContainerStoreContract]
 * holds both this and the real one to. Set [writeFailure] to make every write throw, as a database error would.
 */
class FakeContainerStore(val collection: FakeComicBookCollectionStore = FakeComicBookCollectionStore()) : ContainerStore {
    val containers = mutableMapOf<UUID, Container>()
    private val owners = mutableMapOf<UUID, UUID>()
    var writeFailure: RuntimeException? = null

    init {
        collection.containerById = { containers[UUID.fromString(it.value)] }
    }

    /** Adds a container owned by [userId], as if created earlier; by default it takes the first empty shelf slot. */
    fun givenContainer(
        userId: UUID,
        name: String = "Container",
        kind: ContainerKind = ContainerKind.STACK,
        label: ContainerLabel? = null,
        sortOrder: Int = firstFreeSlot(userId),
        isAutoNamed: Boolean = false,
    ): Container {
        val id = UUID.randomUUID()
        val container = Container(
            ContainerId(id.toString()),
            name,
            kind,
            entryCount = 0,
            createdAtEpochMillis = 0,
            label = label,
            sortOrder = sortOrder,
            isAutoNamed = isAutoNamed,
        )
        containers[id] = container
        owners[id] = userId
        return container
    }

    /** Files [count] comics in [container], e.g. to fill a box to its limit; returns their ids. */
    fun givenEntriesIn(
        container: Container,
        count: Int,
    ): List<UUID> = List(count) { givenEntryIn(container) }

    /** Files a comic in [container]: [comicBook], or a scan the catalog hasn't resolved; returns its id. */
    fun givenEntryIn(
        container: Container,
        comicBook: ComicBook? = null,
    ): UUID = collection.givenEntry(
        owners.getValue(UUID.fromString(container.id.value)),
        Fixtures.comicBookCollectionEntry(
            UUID.randomUUID(),
            scannedBarcode = "%012d".format(collection.rows.size), // its own, so it isn't another copy of one already there
            state = ComicBookCollectionEntryLifecycleState.IN_BOX,
        ).copy(comicBook = comicBook, containerId = container.id),
    )

    private fun firstFreeSlot(userId: UUID): Int {
        val taken = containers.filterKeys { owners[it] == userId }.values.map { it.sortOrder }.toSet()
        return generateSequence(1) { it + 1 }.first { it !in taken }
    }

    override suspend fun list(userId: UUID): List<Container> =
        containers.filterKeys { owners[it] == userId }.values.map { it.counted() }.sortedBy { it.sortOrder }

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
        if (!autoNamed) requireFreeName(userId, containerId, name, kind)
        val container = Container(
            ContainerId(containerId.toString()),
            name,
            kind,
            entryCount = 0,
            createdAtEpochMillis = 0,
            sortOrder = firstFreeSlot(userId),
            isAutoNamed = autoNamed,
        )
        containers[containerId] = container
        owners[containerId] = userId
        return container
    }

    /** Names the user typed are one per kind; the database's unique index refuses another. */
    private fun requireFreeName(
        userId: UUID,
        containerId: UUID,
        name: String,
        kind: ContainerKind,
    ) = check(containers.none { (id, c) -> id != containerId && owners[id] == userId && c.name == name && c.kind == kind && !c.isAutoNamed }) {
        "duplicate key value violates unique constraint \"container_user_name_kind_idx\""
    }

    override suspend fun rename(
        userId: UUID,
        containerId: UUID,
        newName: String,
        autoNamed: Boolean,
    ): Container? = update(userId, containerId) {
        if (!autoNamed) requireFreeName(userId, containerId, newName, it.kind)
        it.copy(name = newName, isAutoNamed = autoNamed)
    }

    override suspend fun updateLabel(
        userId: UUID,
        containerId: UUID,
        label: ContainerLabel?,
    ): Container? = update(userId, containerId) { it.copy(label = label) }

    override suspend fun reorder(
        userId: UUID,
        containerIds: List<UUID>,
    ) {
        updateLayout(userId, containerIds, onlyIfUnarranged = false)
    }

    override suspend fun updateLayout(
        userId: UUID,
        slots: List<UUID?>,
        onlyIfUnarranged: Boolean,
    ): List<Container> {
        writeFailure?.let { throw it }
        val current = containers.filterKeys { owners[it] == userId }.map { (id, c) -> id to c.sortOrder }
        if (onlyIfUnarranged && !ShelfLayout.isInCreationOrder(current)) return list(userId)
        ShelfLayout.assign(current, slots).forEach { (id, slot) -> containers[id] = containers.getValue(id).copy(sortOrder = slot) }
        return list(userId)
    }

    override suspend fun updateEntrySort(
        userId: UUID,
        containerId: UUID,
        sort: ComicBookCollectionSortSpec,
    ): Container? = update(userId, containerId) { it.copy(entrySort = sort) }

    /** The order each user chose for their whole library (FIX-99). */
    private val librarySorts = mutableMapOf<UUID, ComicBookCollectionSortSpec>()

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
        librarySorts[userId] = sort
    }

    override suspend fun delete(
        userId: UUID,
        containerId: UUID,
    ): Boolean {
        val container = owned(userId, containerId) ?: return false
        owners.remove(containerId)
        containers.remove(containerId)
        collection.rows.replaceAll { _, row -> if (row.containerId == container.id) row.copy(containerId = null, containerName = null) else row }
        return true
    }

    override suspend fun moveEntry(
        userId: UUID,
        entryId: UUID,
        containerId: UUID,
    ): EntryMoveResult {
        val container = owned(userId, containerId) ?: return EntryMoveResult.NotFound
        // Its dividers take room too (FEAT-47), and a comic already in it doesn't count against itself.
        if (!container.kind.hasRoomFor(1, occupied = comicsIn(container, except = entryId), dividers = container.dividers.size)) {
            return EntryMoveResult.ContainerFull(container.name, checkNotNull(container.capacity))
        }
        return file(userId, entryId, container)?.let { EntryMoveResult.Moved(it) } ?: EntryMoveResult.NotFound
    }

    override suspend fun moveEntryToOverflow(
        userId: UUID,
        entryId: UUID,
    ): ComicBookCollectionEntry? {
        if (collection.ownerOf(entryId) != userId) return null
        val boxes = list(userId).filter { it.kind == OverflowBox.KIND }
        val overflow = boxes.firstOrNull { OverflowBox.isOverflowName(it.name) && it.hasRoomFor(1) }
            ?: givenContainer(userId, OverflowBox.nextName(boxes.map { it.name }.toSet()), OverflowBox.KIND)
        return file(userId, entryId, overflow)
    }

    private suspend fun file(
        userId: UUID,
        entryId: UUID,
        container: Container?,
    ): ComicBookCollectionEntry? {
        val entry = collection.rows[entryId]?.takeIf { collection.ownerOf(entryId) == userId } ?: return null
        // A scan still waiting on the catalog stays in the queue.
        val isWaiting = entry.state == ComicBookCollectionEntryLifecycleState.PENDING || entry.state == ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED
        val state = when {
            isWaiting -> entry.state
            container == null || container.kind == ContainerKind.STACK -> ComicBookCollectionEntryLifecycleState.IN_STACK
            else -> ComicBookCollectionEntryLifecycleState.IN_BOX
        }
        collection.rows[entryId] = entry.copy(state = state, containerId = container?.id, containerName = container?.name)
        return collection.find(userId, entryId)
    }

    override suspend fun removeFromContainer(
        userId: UUID,
        entryId: UUID,
    ): ComicBookCollectionEntry? = file(userId, entryId, container = null)

    /** Thrown by [containerOf], to check a failed lookup doesn't fail the change that asked. */
    var containerOfFailure: RuntimeException? = null

    override suspend fun containerOf(entryId: UUID): Pair<UUID, UUID>? {
        containerOfFailure?.let { throw it }
        val containerId = collection.rows[entryId]?.containerId?.let { UUID.fromString(it.value) } ?: return null
        return owners[containerId]?.let { it to containerId }
    }

    override suspend fun insertDivider(
        userId: UUID,
        containerId: UUID,
        dividerId: UUID,
        draft: ComicBookDividerDraft,
        position: Int,
    ): DividerChange {
        writeFailure?.let { throw it }
        val container = owned(userId, containerId) ?: return DividerChange.NotFound
        if (container.kind.capacity == null) return DividerChange.NotABox
        if (!container.hasRoomFor(1)) return DividerChange.Full(container.name, checkNotNull(container.capacity))
        val divider = ComicBookDivider(ComicBookDividerId(dividerId.toString()), draft.title, draft.color, position)
        return fitted(container, container.dividers + divider, divider.id)
    }

    override suspend fun updateDivider(
        userId: UUID,
        containerId: UUID,
        dividerId: UUID,
        draft: ComicBookDividerDraft,
    ): DividerChange = changeDivider(userId, containerId, dividerId) { box, id ->
        fitted(box, box.dividers.map { if (it.id == id) it.copy(title = draft.title, color = draft.color) else it })
    }

    override suspend fun moveDivider(
        userId: UUID,
        containerId: UUID,
        dividerId: UUID,
        position: Int,
    ): DividerChange = changeDivider(userId, containerId, dividerId) { box, id ->
        fitted(box, box.dividers.map { if (it.id == id) it.copy(position = position) else it }, id)
    }

    override suspend fun deleteDivider(
        userId: UUID,
        containerId: UUID,
        dividerId: UUID,
    ): DividerChange = changeDivider(userId, containerId, dividerId) { box, id -> fitted(box, box.dividers.filterNot { it.id == id }) }

    private fun changeDivider(
        userId: UUID,
        containerId: UUID,
        dividerId: UUID,
        change: (Container, ComicBookDividerId) -> DividerChange,
    ): DividerChange {
        val container = owned(userId, containerId) ?: return DividerChange.NotFound
        val id = ComicBookDividerId(dividerId.toString())
        return if (container.dividers.any { it.id == id }) change(container, id) else DividerChange.NotFound
    }

    override suspend fun fitDividers(
        userId: UUID,
        containerId: UUID,
    ) {
        writeFailure?.let { throw it }
        owned(userId, containerId)?.let { fitted(it, it.dividers) }
    }

    /** Saves [dividers] fitted to the box and answers the box. */
    private fun fitted(
        container: Container,
        dividers: List<ComicBookDivider>,
        placed: ComicBookDividerId? = null,
    ): DividerChange {
        val updated = container.copy(dividers = BoxContents.fit(dividers, comicsIn(container), placed).sortedBy { it.position })
        containers[UUID.fromString(container.id.value)] = updated
        return DividerChange.Changed(updated)
    }

    private fun comicsIn(
        container: Container,
        except: UUID? = null,
    ) = collection.rows.count { (id, row) -> id != except && row.containerId == container.id }

    private fun Container.counted() = copy(entryCount = comicsIn(this))

    private fun owned(
        userId: UUID,
        containerId: UUID,
    ): Container? = containers[containerId]?.takeIf { owners[containerId] == userId }?.counted()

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
class FakeComicBookBarcodeRepository : ComicBookBarcodeRepository {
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
class FakeAuthStore : AuthStore {
    val users = mutableMapOf<String, AppUser>()

    /** Tokens by Base64 of their hash; the raw token never reaches the store. */
    val tokens = mutableMapOf<String, StoredToken>()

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
class FakeGoogleIdentityVerifier : GoogleIdentityVerifier {
    val identities = mutableMapOf<String, VerifiedGoogleUser>()
    val verified = mutableListOf<String>()

    override suspend fun verify(idToken: String): VerifiedGoogleUser? {
        verified += idToken
        return identities[idToken]
    }
}

/** Catalog lookups by id and by week. Unknown ids are NotFound; set [error] to make every lookup fail. */
class FakeComicBookCatalogRepository : ComicBookCatalogRepository {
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
class FakeComicBookCatalogSearchRepository : ComicBookCatalogSearchRepository {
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
 * The arcs lists in memory, attached to the comics of [collection]. Kept by the rules [UserStoryArcStoreContract] holds
 * both this and the real one to: one copy of a catalog arc, one name per arc of your own, and catalog arcs taken off a
 * list stay off it (FEAT-46).
 */
class FakeUserStoryArcStore(val collection: FakeComicBookCollectionStore = FakeComicBookCollectionStore()) : UserStoryArcStore {
    private val arcs = mutableMapOf<UUID, Pair<UUID, UserStoryArc>>()

    /** (userId, catalog arc) for every catalog arc a user took off their list. */
    private val dismissed = mutableSetOf<Pair<UUID, StoryArcId>>()

    /** (arcId, entryId) for every comic an arc is attached to. */
    private val attached = mutableSetOf<Pair<UUID, UUID>>()
    var failure: RuntimeException? = null

    init {
        collection.arcsOn = { entryId ->
            attached.filter { it.second == entryId }.mapNotNull { arcs[it.first]?.second }.sortedBy { it.name.lowercase() }.map { it.ref }
        }
    }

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
        attached += entryIds.filter { collection.ownerOf(it) == userId }.map { arcId to it }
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

/** A pull list kept in memory, by the rules [PullListStoreContract] holds both this and the real one to. */
class FakePullListStore : PullListStore {
    private val entries = mutableMapOf<UUID, LinkedHashMap<String, PullListEntry>>()
    private val marks = mutableMapOf<UUID, MutableSet<PullListMark>>()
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
