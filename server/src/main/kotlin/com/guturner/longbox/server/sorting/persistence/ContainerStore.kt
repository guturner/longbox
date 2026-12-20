package com.guturner.longbox.server.sorting.persistence

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.labeling.constants.ContainerLabelLogo
import com.guturner.longbox.domain.labeling.constants.ContainerLabelTextPosition
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSortField
import com.guturner.longbox.domain.sorting.constants.ComicBookDividerColor
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.BoxContents
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortLevel
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.ComicBookDivider
import com.guturner.longbox.domain.sorting.entities.ComicBookDividerDraft
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.entities.ShelfLayout
import com.guturner.longbox.server.collecting.persistence.EntryContainerAssigner
import com.guturner.longbox.server.collecting.persistence.EntryMoveResult
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.common.instant
import com.guturner.longbox.server.common.prepare
import com.guturner.longbox.server.common.queryList
import com.guturner.longbox.server.common.querySingle
import com.guturner.longbox.server.common.update
import com.guturner.longbox.server.sorting.mappers.ComicBookCollectionEntryMapper.asComicBookCollectionEntry
import kotlinx.serialization.json.Json
import java.sql.Connection
import java.sql.ResultSet
import java.time.Instant
import java.util.UUID

interface ContainerStore : EntryContainerAssigner {
    suspend fun list(userId: UUID): List<Container>
    suspend fun find(
        userId: UUID,
        containerId: UUID,
    ): Container?

    /** [autoNamed]: [name] was worked out from the titles inside, not typed (FEAT-37). */
    suspend fun insert(
        userId: UUID,
        containerId: UUID,
        name: String,
        kind: ContainerKind,
        autoNamed: Boolean = false,
    ): Container

    /** [autoNamed]: [newName] was worked out from the titles inside, not typed (FEAT-37). */
    suspend fun rename(
        userId: UUID,
        containerId: UUID,
        newName: String,
        autoNamed: Boolean = false,
    ): Container?
    suspend fun updateLabel(
        userId: UUID,
        containerId: UUID,
        label: ContainerLabel?,
    ): Container?

    /** Puts the given containers in shelf slots 1..n, in the order given (see [updateLayout]). */
    suspend fun reorder(
        userId: UUID,
        containerIds: List<UUID>,
    )

    /**
     * Saves the shelf layout ([slots]: index i is slot i, null is empty) as each container's
     * 1-based sort_order, placing any container it leaves out per [ShelfLayout.assign]. With
     * [onlyIfUnarranged], nothing changes unless the shelves are still in creation order.
     * Returns the user's containers as they now stand.
     */
    suspend fun updateLayout(
        userId: UUID,
        slots: List<UUID?>,
        onlyIfUnarranged: Boolean = false,
    ): List<Container>

    /** Saves how the container's comics are ordered (empty for the default order); null if it isn't the user's. */
    suspend fun updateEntrySort(
        userId: UUID,
        containerId: UUID,
        sort: ComicBookCollectionSortSpec,
    ): Container?

    /** The order the user's whole library shows in (FIX-99); empty until they've chosen one. */
    suspend fun librarySort(userId: UUID): ComicBookCollectionSortSpec

    /** Keeps the order the user chose for their whole library, in place of any before it; empty goes back to the default. */
    suspend fun saveLibrarySort(
        userId: UUID,
        sort: ComicBookCollectionSortSpec,
    )
    suspend fun delete(
        userId: UUID,
        containerId: UUID,
    ): Boolean
    suspend fun removeFromContainer(
        userId: UUID,
        entryId: UUID,
    ): ComicBookCollectionEntry?

    /** The owner and container of the comic [entryId], or null when it isn't in one (FEAT-37). */
    suspend fun containerOf(entryId: UUID): Pair<UUID, UUID>?

    /**
     * Puts a divider in the user's box at [position] (FEAT-47), the box's other dividers fitted around it. Refused
     * for a stack, and for a box with no room: a divider takes the room of one comic.
     */
    suspend fun insertDivider(
        userId: UUID,
        containerId: UUID,
        dividerId: UUID,
        draft: ComicBookDividerDraft,
        position: Int,
    ): DividerChange

    /** Changes what a divider says and its colour. */
    suspend fun updateDivider(
        userId: UUID,
        containerId: UUID,
        dividerId: UUID,
        draft: ComicBookDividerDraft,
    ): DividerChange

    /** Moves a divider to [position], the box's other dividers fitted around it. */
    suspend fun moveDivider(
        userId: UUID,
        containerId: UUID,
        dividerId: UUID,
        position: Int,
    ): DividerChange

    suspend fun deleteDivider(
        userId: UUID,
        containerId: UUID,
        dividerId: UUID,
    ): DividerChange

    /**
     * Fits the user's box's dividers to the comics in it after some left (FEAT-47): one now past the end moves to the
     * end, and keeps that place. Nothing happens for a container that isn't the user's.
     */
    suspend fun fitDividers(
        userId: UUID,
        containerId: UUID,
    )
}

/** What came of changing a box's dividers (FEAT-47). */
sealed interface DividerChange {
    /** Done: the box as it now stands. */
    data class Changed(val container: Container) : DividerChange

    /** The box, or the divider in it, isn't the user's. */
    data object NotFound : DividerChange

    /** Dividers only go in boxes. */
    data object NotABox : DividerChange

    /** No room for another divider. */
    data class Full(
        val containerName: String,
        val capacity: Int,
    ) : DividerChange
}

class JdbcContainerStore(
    private val db: Database,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : ContainerStore {

    override suspend fun list(userId: UUID): List<Container> = db.transaction { listContainers(userId) }

    private fun Connection.listContainers(userId: UUID): List<Container> = prepare(
        """
            select c.id, c.name, c.kind, c.created_at, c.sort_order, c.label_logo, c.label_text,
                   c.label_text_position, c.label_show_in_qr, c.entry_sort, c.auto_named, count(e.id) as entry_count
            from container c
            left join collection_entry e on e.container_id = c.id
            where c.user_id = ?
            group by c.id, c.name, c.kind, c.created_at, c.sort_order, c.label_logo, c.label_text,
                     c.label_text_position, c.label_show_in_qr, c.entry_sort, c.auto_named
            order by c.sort_order, c.created_at
        """.trimIndent(),
        userId,
    ).queryList(::asContainer).let { withDividers(it) }

    override suspend fun find(
        userId: UUID,
        containerId: UUID,
    ): Container? = db.transaction { findContainer(userId, containerId) }

    private fun Connection.findContainer(
        userId: UUID,
        containerId: UUID,
    ): Container? = prepare(
        """
        select c.id, c.name, c.kind, c.created_at, c.sort_order, c.label_logo, c.label_text,
               c.label_text_position, c.label_show_in_qr, c.entry_sort, c.auto_named, count(e.id) as entry_count
        from container c
        left join collection_entry e on e.container_id = c.id
        where c.user_id = ? and c.id = ?
        group by c.id, c.name, c.kind, c.created_at, c.sort_order, c.label_logo, c.label_text,
                 c.label_text_position, c.label_show_in_qr, c.entry_sort, c.auto_named
        """.trimIndent(),
        userId,
        containerId,
    ).querySingle(::asContainer)?.let { withDividers(listOf(it)).single() }

    override suspend fun insert(
        userId: UUID,
        containerId: UUID,
        name: String,
        kind: ContainerKind,
        autoNamed: Boolean,
    ): Container = db.transaction { insertContainer(userId, containerId, name, kind, autoNamed) }

    private fun Connection.insertContainer(
        userId: UUID,
        containerId: UUID,
        name: String,
        kind: ContainerKind,
        autoNamed: Boolean = false,
    ): Container {
        // sort_order is the 1-based shelf slot, so a new container takes the first empty slot.
        // There are at most n containers, so one of slots 1..n+1 is always free.
        val nextOrder = prepare(
            """
            select min(s) from generate_series(1, (select count(*) + 1 from container where user_id = ?)) s
            where not exists (select 1 from container where user_id = ? and sort_order = s)
            """.trimIndent(),
            userId,
            userId,
        ).querySingle { it.getInt(1) } ?: 1
        prepare(
            "insert into container (id, user_id, name, kind, sort_order, auto_named) values (?, ?, ?, ?, ?, ?)",
            containerId,
            userId,
            name,
            kind.name,
            nextOrder,
            autoNamed,
        ).update()
        return Container(
            id = ContainerId(containerId.toString()),
            name = name,
            kind = kind,
            entryCount = 0,
            createdAtEpochMillis = Instant.now().toEpochMilli(),
            sortOrder = nextOrder,
            isAutoNamed = autoNamed,
        )
    }

    override suspend fun rename(
        userId: UUID,
        containerId: UUID,
        newName: String,
        autoNamed: Boolean,
    ): Container? = db.transaction {
        val updated = prepare(
            "update container set name = ?, auto_named = ? where id = ? and user_id = ?",
            newName,
            autoNamed,
            containerId,
            userId,
        ).update()
        if (updated == 0) return@transaction null
        prepare(
            """
            select c.id, c.name, c.kind, c.created_at, c.sort_order, c.label_logo, c.label_text,
                   c.label_text_position, c.label_show_in_qr, c.entry_sort, c.auto_named, count(e.id) as entry_count
            from container c left join collection_entry e on e.container_id = c.id
            where c.id = ?
            group by c.id, c.name, c.kind, c.created_at, c.sort_order, c.label_logo, c.label_text,
                     c.label_text_position, c.label_show_in_qr, c.entry_sort, c.auto_named
            """.trimIndent(),
            containerId,
        ).querySingle(::asContainer)?.let { withDividers(listOf(it)).single() }
    }

    override suspend fun updateLabel(
        userId: UUID,
        containerId: UUID,
        label: ContainerLabel?,
    ): Container? = db.transaction {
        val updated = prepare(
            "update container set label_logo = ?, label_text = ?, label_text_position = ?, label_show_in_qr = ? where id = ? and user_id = ?",
            label?.logo?.name,
            label?.text?.takeIf { it.isNotEmpty() },
            label?.textPosition?.name,
            label?.showInQr ?: true,
            containerId,
            userId,
        ).update()
        if (updated == 0) return@transaction null
        prepare(
            """
            select c.id, c.name, c.kind, c.created_at, c.sort_order, c.label_logo, c.label_text,
                   c.label_text_position, c.label_show_in_qr, c.entry_sort, c.auto_named, count(e.id) as entry_count
            from container c left join collection_entry e on e.container_id = c.id
            where c.id = ?
            group by c.id, c.name, c.kind, c.created_at, c.sort_order, c.label_logo, c.label_text,
                     c.label_text_position, c.label_show_in_qr, c.entry_sort, c.auto_named
            """.trimIndent(),
            containerId,
        ).querySingle(::asContainer)?.let { withDividers(listOf(it)).single() }
    }

    // The listed containers fill slots 1..n in order; with gaps now meaning empty shelf slots,
    // containers left out are placed like any other layout save rather than left to collide.
    override suspend fun reorder(
        userId: UUID,
        containerIds: List<UUID>,
    ) {
        updateLayout(userId, containerIds)
    }

    override suspend fun updateLayout(
        userId: UUID,
        slots: List<UUID?>,
        onlyIfUnarranged: Boolean,
    ): List<Container> = db.transaction {
        // Locked in creation order: the order isInCreationOrder checks, and the tie-break for assign.
        val current = prepare(
            "select id, sort_order from container where user_id = ? order by created_at, id for update",
            userId,
        ).queryList { it.getObject("id", UUID::class.java) to it.getInt("sort_order") }

        if (onlyIfUnarranged && !ShelfLayout.isInCreationOrder(current)) return@transaction listContainers(userId)

        val assigned = ShelfLayout.assign(current, slots)
        // (user_id, sort_order) is unique and checked row by row, so park every row at a distinct
        // negative slot (never used by real rows) before writing the final ones.
        current.forEachIndexed { index, (id, _) ->
            prepare("update container set sort_order = ? where id = ? and user_id = ?", -(index + 1), id, userId).update()
        }
        assigned.forEach { (id, slot) ->
            prepare("update container set sort_order = ? where id = ? and user_id = ?", slot, id, userId).update()
        }
        listContainers(userId)
    }

    override suspend fun updateEntrySort(
        userId: UUID,
        containerId: UUID,
        sort: ComicBookCollectionSortSpec,
    ): Container? {
        val updated = db.transaction {
            prepare("update container set entry_sort = ? where id = ? and user_id = ?", asEntrySortText(sort), containerId, userId).update()
        }
        return if (updated == 0) null else find(userId, containerId)
    }

    override suspend fun librarySort(userId: UUID): ComicBookCollectionSortSpec = db.transaction {
        prepare("select entry_sort from library_sort where user_id = ?", userId).querySingle { rs -> asEntrySort(rs.getString("entry_sort")) }
    } ?: ComicBookCollectionSortSpec()

    override suspend fun saveLibrarySort(
        userId: UUID,
        sort: ComicBookCollectionSortSpec,
    ) = db.transaction {
        val text = asEntrySortText(sort)
        if (text == null) {
            prepare("delete from library_sort where user_id = ?", userId).update()
        } else {
            prepare(
                """
                insert into library_sort (user_id, entry_sort) values (?, ?)
                on conflict (user_id) do update set entry_sort = excluded.entry_sort, updated_at = now()
                """.trimIndent(),
                userId,
                text,
            ).update()
        }
        Unit
    }

    override suspend fun delete(
        userId: UUID,
        containerId: UUID,
    ): Boolean = db.transaction {
        prepare("delete from container where id = ? and user_id = ?", containerId, userId).update() == 1
    }

    override suspend fun moveEntry(
        userId: UUID,
        entryId: UUID,
        containerId: UUID,
    ): EntryMoveResult = db.transaction {
        // Locking the container row makes moves into it take turns, so moves at the same time
        // (a multi-select move, or two devices) can't overfill it between counting and moving.
        val (name, kind) = prepare("select name, kind from container where id = ? and user_id = ? for update", containerId, userId)
            .querySingle { it.getString("name") to ContainerKind.valueOf(it.getString("kind")) }
            ?: return@transaction EntryMoveResult.NotFound

        // Each divider in the box takes the room of one comic (FEAT-47).
        val capacity = kind.capacity?.let { (it - countDividersIn(containerId)).coerceAtLeast(0) }
        if (capacity != null && countEntriesIn(containerId, except = entryId) >= capacity) {
            return@transaction EntryMoveResult.ContainerFull(name, capacity)
        }
        fileEntry(userId, entryId, containerId, kind)?.let { EntryMoveResult.Moved(it) } ?: EntryMoveResult.NotFound
    }

    override suspend fun moveEntryToOverflow(
        userId: UUID,
        entryId: UUID,
    ): ComicBookCollectionEntry? = db.transaction {
        val isUsers = prepare("select 1 from collection_entry where id = ? and user_id = ?", entryId, userId).querySingle { true } ?: false
        if (!isUsers) return@transaction null

        // Locking the user's containers makes overflows take turns, so two at once share a box
        // rather than both making a new one.
        prepare("select id from container where user_id = ? for update", userId).queryList { }

        val capacity = checkNotNull(ContainerKind.LONG_BOX.capacity)
        val withRoom = prepare(
            """
            select c.id
            from container c
            left join collection_entry e on e.container_id = c.id and e.id <> ?
            where c.user_id = ? and c.kind = 'LONG_BOX' and c.name ~ ?
            group by c.id, c.created_at
            having count(e.id) + (select count(*) from container_divider d where d.container_id = c.id) < ?
            order by c.created_at, c.id
            limit 1
            """.trimIndent(),
            entryId,
            userId,
            OVERFLOW_NAME_PATTERN,
            capacity,
        ).querySingle { it.getObject("id", UUID::class.java) }

        val overflowId = withRoom ?: UUID.randomUUID().also { insertContainer(userId, it, nextOverflowName(userId), ContainerKind.LONG_BOX) }
        fileEntry(userId, entryId, overflowId, ContainerKind.LONG_BOX)
    }

    private fun Connection.countEntriesIn(
        containerId: UUID,
        except: UUID? = null,
    ): Int = prepare("select count(*) from collection_entry where container_id = ? and id is distinct from ?", containerId, except)
        .querySingle { it.getInt(1) } ?: 0

    private fun Connection.countDividersIn(containerId: UUID): Int =
        prepare("select count(*) from container_divider where container_id = ?", containerId).querySingle { it.getInt(1) } ?: 0

    /** [containers] with their dividers, front to back (FEAT-47). */
    private fun Connection.withDividers(containers: List<Container>): List<Container> {
        if (containers.isEmpty()) return containers
        val ids = containers.map { UUID.fromString(it.id.value) }
        val dividers = prepare(
            "select id, container_id, title, color, position from container_divider where container_id = any(?) order by position, created_at",
            createArrayOf("uuid", ids.toTypedArray()),
        ).queryList { rs -> rs.getObject("container_id", UUID::class.java).toString() to asDivider(rs) }
            .groupBy({ it.first }, { it.second })
        return containers.map { container -> dividers[container.id.value]?.let { container.copy(dividers = it) } ?: container }
    }

    private fun asDivider(rs: ResultSet) = ComicBookDivider(
        id = ComicBookDividerId(rs.getObject("id", UUID::class.java).toString()),
        title = rs.getString("title"),
        color = ComicBookDividerColor.entries.firstOrNull { it.name == rs.getString("color") } ?: ComicBookDividerColor.BLACK,
        position = rs.getInt("position"),
    )

    /**
     * Locks the user's container for a change to its dividers, so changes at the same time take turns; null when it
     * isn't the user's.
     */
    private fun Connection.lockContainer(
        userId: UUID,
        containerId: UUID,
    ): Pair<String, ContainerKind>? = prepare("select name, kind from container where id = ? and user_id = ? for update", containerId, userId)
        .querySingle { it.getString("name") to ContainerKind.valueOf(it.getString("kind")) }

    /** Saves the positions [BoxContents.fit] gives the box's dividers, [placed] keeping the place it was just given. */
    private fun Connection.saveFittedDividers(
        containerId: UUID,
        placed: UUID? = null,
    ) {
        val dividers = prepare("select id, title, color, position from container_divider where container_id = ?", containerId).queryList(::asDivider)
        val fitted = BoxContents.fit(dividers, countEntriesIn(containerId), placed?.let { ComicBookDividerId(it.toString()) })
        val before = dividers.associate { it.id to it.position }
        fitted.filter { before[it.id] != it.position }.forEach { divider ->
            prepare("update container_divider set position = ? where id = ?", divider.position, UUID.fromString(divider.id.value)).update()
        }
    }

    override suspend fun insertDivider(
        userId: UUID,
        containerId: UUID,
        dividerId: UUID,
        draft: ComicBookDividerDraft,
        position: Int,
    ): DividerChange = db.transaction {
        val (name, kind) = lockContainer(userId, containerId) ?: return@transaction DividerChange.NotFound
        val boxCapacity = kind.capacity ?: return@transaction DividerChange.NotABox
        val dividers = countDividersIn(containerId)
        if (countEntriesIn(containerId) + dividers >= boxCapacity) {
            return@transaction DividerChange.Full(name, (boxCapacity - dividers).coerceAtLeast(0))
        }
        prepare(
            "insert into container_divider (id, container_id, title, color, position) values (?, ?, ?, ?, ?)",
            dividerId,
            containerId,
            draft.title,
            draft.color.name,
            position.coerceAtLeast(0),
        ).update()
        saveFittedDividers(containerId, placed = dividerId)
        changed(userId, containerId)
    }

    override suspend fun updateDivider(
        userId: UUID,
        containerId: UUID,
        dividerId: UUID,
        draft: ComicBookDividerDraft,
    ): DividerChange = db.transaction {
        lockContainer(userId, containerId) ?: return@transaction DividerChange.NotFound
        val updated = prepare(
            "update container_divider set title = ?, color = ? where id = ? and container_id = ?",
            draft.title,
            draft.color.name,
            dividerId,
            containerId,
        ).update()
        if (updated == 0) DividerChange.NotFound else changed(userId, containerId)
    }

    override suspend fun moveDivider(
        userId: UUID,
        containerId: UUID,
        dividerId: UUID,
        position: Int,
    ): DividerChange = db.transaction {
        lockContainer(userId, containerId) ?: return@transaction DividerChange.NotFound
        val updated = prepare(
            "update container_divider set position = ? where id = ? and container_id = ?",
            position.coerceAtLeast(0),
            dividerId,
            containerId,
        ).update()
        if (updated == 0) return@transaction DividerChange.NotFound
        saveFittedDividers(containerId, placed = dividerId)
        changed(userId, containerId)
    }

    override suspend fun deleteDivider(
        userId: UUID,
        containerId: UUID,
        dividerId: UUID,
    ): DividerChange = db.transaction {
        lockContainer(userId, containerId) ?: return@transaction DividerChange.NotFound
        val deleted = prepare("delete from container_divider where id = ? and container_id = ?", dividerId, containerId).update()
        if (deleted == 0) return@transaction DividerChange.NotFound
        saveFittedDividers(containerId)
        changed(userId, containerId)
    }

    override suspend fun fitDividers(
        userId: UUID,
        containerId: UUID,
    ) = db.transaction {
        if (lockContainer(userId, containerId) != null) saveFittedDividers(containerId)
    }

    private fun Connection.changed(
        userId: UUID,
        containerId: UUID,
    ): DividerChange = findContainer(userId, containerId)?.let { DividerChange.Changed(it) } ?: DividerChange.NotFound

    /** "Overflow", or "Overflow 2", "Overflow 3"… when the user already has a long box by that name. */
    private fun Connection.nextOverflowName(userId: UUID): String {
        val taken = prepare("select name from container where user_id = ? and kind = 'LONG_BOX'", userId).queryList { it.getString("name") }.toSet()
        return generateSequence(1) { it + 1 }.map { if (it == 1) OVERFLOW_NAME else "$OVERFLOW_NAME $it" }.first { it !in taken }
    }

    /** Sets the entry's container and status; null when the entry isn't the user's. */
    private fun Connection.fileEntry(
        userId: UUID,
        entryId: UUID,
        containerId: UUID,
        kind: ContainerKind,
    ): ComicBookCollectionEntry? {
        val newStatus = if (kind == ContainerKind.STACK) "IN_STACK" else "IN_BOX"

        // A scan still waiting on the catalog keeps its PENDING/LOOKUP_FAILED status, or the scan
        // worker (which only claims those) would never look it up; markResolved files it later.
        val updated = prepare(
            """
            update collection_entry
            set container_id = ?,
                status = case when status in ('PENDING', 'LOOKUP_FAILED') then status else ? end
            where id = ? and user_id = ?
            """.trimIndent(),
            containerId,
            newStatus,
            entryId,
            userId,
        ).update()
        if (updated == 0) return null

        return prepare(
            """
            select e.id, e.scanned_code, e.status, e.owned_cover_name, e.added_at, e.copy_count, e.linked_by_hand,
                   e.container_id, c.name as container_name, i.payload::text as payload,
                   a.title_alias, a.issue_number_alias
            from collection_entry e
            left join catalog_issue i on i.id = e.issue_id
            left join comic_book_alias a on a.user_id = e.user_id and a.issue_id = e.issue_id
            left join container c on c.id = e.container_id
            where e.id = ?
            """.trimIndent(),
            entryId,
        ).querySingle { asComicBookCollectionEntry(json, it) }
    }

    override suspend fun containerOf(entryId: UUID): Pair<UUID, UUID>? = db.transaction {
        prepare("select user_id, container_id from collection_entry where id = ? and container_id is not null", entryId)
            .querySingle { it.getObject("user_id", UUID::class.java) to it.getObject("container_id", UUID::class.java) }
    }

    override suspend fun removeFromContainer(
        userId: UUID,
        entryId: UUID,
    ): ComicBookCollectionEntry? = db.transaction {
        val updated = prepare(
            """
            update collection_entry
            set container_id = null,
                status = case when status in ('PENDING', 'LOOKUP_FAILED') then status else 'IN_STACK' end
            where id = ? and user_id = ?
            """.trimIndent(),
            entryId,
            userId,
        ).update()
        if (updated == 0) return@transaction null

        prepare(
            """
            select e.id, e.scanned_code, e.status, e.owned_cover_name, e.added_at, e.copy_count, e.linked_by_hand,
                   e.container_id, null as container_name, i.payload::text as payload,
                   a.title_alias, a.issue_number_alias
            from collection_entry e
            left join catalog_issue i on i.id = e.issue_id
            left join comic_book_alias a on a.user_id = e.user_id and a.issue_id = e.issue_id
            where e.id = ?
            """.trimIndent(),
            entryId,
        ).querySingle { asComicBookCollectionEntry(json, it) }
    }

    private fun asContainer(rs: ResultSet): Container {
        val logoSlug = rs.getString("label_logo")?.let { slug ->
            ContainerLabelLogo.entries.firstOrNull { it.name == slug }
        }
        val label = logoSlug?.let {
            ContainerLabel(
                logo = it,
                text = rs.getString("label_text") ?: "",
                textPosition = rs.getString("label_text_position")
                    ?.let { pos -> ContainerLabelTextPosition.entries.firstOrNull { e -> e.name == pos } }
                    ?: ContainerLabelTextPosition.NONE,
                showInQr = rs.getBoolean("label_show_in_qr"),
            )
        }
        return Container(
            id = ContainerId(rs.getObject("id", UUID::class.java).toString()),
            name = rs.getString("name"),
            kind = ContainerKind.valueOf(rs.getString("kind")),
            entryCount = rs.getInt("entry_count"),
            createdAtEpochMillis = rs.instant("created_at")!!.toEpochMilli(),
            label = label,
            sortOrder = rs.getInt("sort_order"),
            entrySort = asEntrySort(rs.getString("entry_sort")),
            isAutoNamed = rs.getBoolean("auto_named"),
        )
    }
}

/** Where comics go when a box they were scanned into is full (FIX-72); V13 made the first ones. */
internal const val OVERFLOW_NAME = "Overflow"

/** "Overflow", "Overflow 2", "Overflow 3"…, as a Postgres regular expression. */
private const val OVERFLOW_NAME_PATTERN = "^$OVERFLOW_NAME( [0-9]+)?$"

/** "TITLE asc,ISSUE_NUMBER desc", or null for the default order. */
internal fun asEntrySortText(sort: ComicBookCollectionSortSpec): String? =
    sort.levels.takeIf { it.isNotEmpty() }?.joinToString(",") { "${it.field.name} ${if (it.ascending) "asc" else "desc"}" }

/** Reads [asEntrySortText]'s text back; levels it can't read are left out. */
internal fun asEntrySort(text: String?): ComicBookCollectionSortSpec = ComicBookCollectionSortSpec(
    text.orEmpty().split(',').mapNotNull { level ->
        val (field, direction) = level.trim().split(' ').takeIf { it.size == 2 } ?: return@mapNotNull null
        ComicBookCollectionSortField.entries.firstOrNull { it.name == field }?.let { ComicBookCollectionSortLevel(it, direction != "desc") }
    },
)
