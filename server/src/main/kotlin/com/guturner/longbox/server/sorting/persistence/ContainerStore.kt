package com.guturner.longbox.server.sorting.persistence

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.labeling.constants.ContainerLabelLogo
import com.guturner.longbox.domain.labeling.constants.ContainerLabelTextPosition
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSortField
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortLevel
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.entities.ShelfLayout
import com.guturner.longbox.server.collecting.persistence.EntryContainerAssigner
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
    suspend fun insert(
        userId: UUID,
        containerId: UUID,
        name: String,
        kind: ContainerKind,
    ): Container
    suspend fun rename(
        userId: UUID,
        containerId: UUID,
        newName: String,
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
    suspend fun delete(
        userId: UUID,
        containerId: UUID,
    ): Boolean
    suspend fun removeFromContainer(
        userId: UUID,
        entryId: UUID,
    ): ComicBookCollectionEntry?
}

class JdbcContainerStore(
    private val db: Database,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : ContainerStore {

    override suspend fun list(userId: UUID): List<Container> = db.transaction { listContainers(userId) }

    private fun Connection.listContainers(userId: UUID): List<Container> = prepare(
        """
            select c.id, c.name, c.kind, c.created_at, c.sort_order, c.label_logo, c.label_text,
                   c.label_text_position, c.label_show_in_qr, c.entry_sort, count(e.id) as entry_count
            from container c
            left join collection_entry e on e.container_id = c.id
            where c.user_id = ?
            group by c.id, c.name, c.kind, c.created_at, c.sort_order, c.label_logo, c.label_text,
                     c.label_text_position, c.label_show_in_qr, c.entry_sort
            order by c.sort_order, c.created_at
        """.trimIndent(),
        userId,
    ).queryList(::asContainer)

    override suspend fun find(
        userId: UUID,
        containerId: UUID,
    ): Container? = db.transaction {
        prepare(
            """
            select c.id, c.name, c.kind, c.created_at, c.sort_order, c.label_logo, c.label_text,
                   c.label_text_position, c.label_show_in_qr, c.entry_sort, count(e.id) as entry_count
            from container c
            left join collection_entry e on e.container_id = c.id
            where c.user_id = ? and c.id = ?
            group by c.id, c.name, c.kind, c.created_at, c.sort_order, c.label_logo, c.label_text,
                     c.label_text_position, c.label_show_in_qr, c.entry_sort
            """.trimIndent(),
            userId,
            containerId,
        ).querySingle(::asContainer)
    }

    override suspend fun insert(
        userId: UUID,
        containerId: UUID,
        name: String,
        kind: ContainerKind,
    ): Container = db.transaction {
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
            "insert into container (id, user_id, name, kind, sort_order) values (?, ?, ?, ?, ?)",
            containerId,
            userId,
            name,
            kind.name,
            nextOrder,
        ).update()
        Container(
            id = ContainerId(containerId.toString()),
            name = name,
            kind = kind,
            entryCount = 0,
            createdAtEpochMillis = Instant.now().toEpochMilli(),
            sortOrder = nextOrder,
        )
    }

    override suspend fun rename(
        userId: UUID,
        containerId: UUID,
        newName: String,
    ): Container? = db.transaction {
        val updated = prepare(
            "update container set name = ? where id = ? and user_id = ?",
            newName,
            containerId,
            userId,
        ).update()
        if (updated == 0) return@transaction null
        prepare(
            """
            select c.id, c.name, c.kind, c.created_at, c.sort_order, c.label_logo, c.label_text,
                   c.label_text_position, c.label_show_in_qr, c.entry_sort, count(e.id) as entry_count
            from container c left join collection_entry e on e.container_id = c.id
            where c.id = ?
            group by c.id, c.name, c.kind, c.created_at, c.sort_order, c.label_logo, c.label_text,
                     c.label_text_position, c.label_show_in_qr, c.entry_sort
            """.trimIndent(),
            containerId,
        ).querySingle(::asContainer)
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
                   c.label_text_position, c.label_show_in_qr, c.entry_sort, count(e.id) as entry_count
            from container c left join collection_entry e on e.container_id = c.id
            where c.id = ?
            group by c.id, c.name, c.kind, c.created_at, c.sort_order, c.label_logo, c.label_text,
                     c.label_text_position, c.label_show_in_qr, c.entry_sort
            """.trimIndent(),
            containerId,
        ).querySingle(::asContainer)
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
    ): ComicBookCollectionEntry? = db.transaction {
        // Check ownership of both entry and container before mutating.
        val containerUserId = prepare("select user_id from container where id = ?", containerId)
            .querySingle { it.getObject("user_id", UUID::class.java) }
        if (containerUserId != userId) return@transaction null

        val kind = prepare("select kind from container where id = ?", containerId)
            .querySingle { it.getString("kind") } ?: return@transaction null
        val newStatus = if (kind == "STACK") "IN_STACK" else "IN_BOX"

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
        if (updated == 0) return@transaction null

        prepare(
            """
            select e.id, e.scanned_code, e.status, e.owned_cover_name, e.added_at, e.copy_count,
                   e.container_id, c.name as container_name, i.payload::text as payload
            from collection_entry e
            left join catalog_issue i on i.id = e.issue_id
            left join container c on c.id = e.container_id
            where e.id = ?
            """.trimIndent(),
            entryId,
        ).querySingle { asComicBookCollectionEntry(json, it) }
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
            select e.id, e.scanned_code, e.status, e.owned_cover_name, e.added_at, e.copy_count,
                   e.container_id, null as container_name, i.payload::text as payload
            from collection_entry e
            left join catalog_issue i on i.id = e.issue_id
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
        )
    }
}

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
