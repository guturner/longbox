package com.guturner.longbox.server.tagging.persistence

import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.constants.UserStoryArcColor
import com.guturner.longbox.domain.tagging.constants.UserStoryArcSortField
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.common.prepare
import com.guturner.longbox.server.common.queryList
import com.guturner.longbox.server.common.querySingle
import com.guturner.longbox.server.common.update
import java.sql.Connection
import java.sql.ResultSet
import java.util.UUID

/**
 * The account's list of story arcs, and which comics each is attached to (FEAT-33). Catalog arcs taken off the list
 * are remembered, so the comics' own arcs don't put them back (FEAT-46).
 */
interface UserStoryArcStore {
    /** The user's arcs, by name. */
    suspend fun list(userId: UUID): List<UserStoryArc>
    suspend fun insert(
        userId: UUID,
        arcId: UUID,
        draft: UserStoryArcDraft,
    ): SaveArcResult
    suspend fun update(
        userId: UUID,
        arcId: UUID,
        draft: UserStoryArcDraft,
    ): SaveArcResult

    /** False when the arc isn't the user's. A catalog arc is remembered as taken off, so [addCatalogArcs] skips it. */
    suspend fun delete(
        userId: UUID,
        arcId: UUID,
    ): Boolean

    /** Attaches the arc to those of [entryIds] that are the user's; false when the arc isn't. */
    suspend fun attach(
        userId: UUID,
        arcId: UUID,
        entryIds: List<UUID>,
    ): Boolean

    /** Detaches the arc from the comic, if it was attached; false when the arc isn't the user's. */
    suspend fun detach(
        userId: UUID,
        arcId: UUID,
        entryId: UUID,
    ): Boolean

    /**
     * Puts the catalog [arcs] on the user's list that aren't on it already, under the catalog's name and with no colour
     * or alias (FEAT-46). Arcs the user took off the list stay off. Answers how many it added.
     */
    suspend fun addCatalogArcs(
        userId: UUID,
        arcs: Collection<StoryArcRef>,
    ): Int

    /** Every saved catalog arc, on anyone's list, from a catalog other than [source] (FEAT-45). */
    suspend fun catalogArcsOutside(source: IntegrationId): List<SavedCatalogArc>

    /** Points a saved arc at [catalogId]; false when its user already has that arc saved, so it's left as it was. */
    suspend fun relink(
        arcId: UUID,
        catalogId: StoryArcId,
    ): Boolean

    /** The order the user chose for their list (FIX-98); null until they've chosen one. */
    suspend fun sort(userId: UUID): UserStoryArcSort?

    /** Keeps the order the user chose for their list, in place of any before it. */
    suspend fun saveSort(
        userId: UUID,
        sort: UserStoryArcSort,
    )
}

/** A catalog arc on someone's list, for moving saved arcs between catalogs (FEAT-45). */
data class SavedCatalogArc(
    val arcId: UUID,
    val name: String,
    val catalogId: StoryArcId,
)

/** What came of saving an arc. */
sealed interface SaveArcResult {
    data class Saved(val arc: UserStoryArc) : SaveArcResult

    /** The same catalog arc, or an arc of the user's own with the same name, is already on the list. */
    data object Clash : SaveArcResult

    /** The arc to change isn't the user's. */
    data object NotFound : SaveArcResult
}

class JdbcUserStoryArcStore(private val db: Database) : UserStoryArcStore {

    override suspend fun sort(userId: UUID): UserStoryArcSort? = db.transaction {
        prepare("select field, ascending from story_arc_sort where user_id = ?", userId).querySingle { rs ->
            // A field this version doesn't know (written by a newer one) reads as no choice.
            UserStoryArcSortField.entries.firstOrNull { it.name == rs.getString("field") }?.let { UserStoryArcSort(it, rs.getBoolean("ascending")) }
        }
    }

    override suspend fun saveSort(
        userId: UUID,
        sort: UserStoryArcSort,
    ) = db.transaction {
        prepare(
            """
            insert into story_arc_sort (user_id, field, ascending) values (?, ?, ?)
            on conflict (user_id) do update set field = excluded.field, ascending = excluded.ascending, updated_at = now()
            """.trimIndent(),
            userId,
            sort.field.name,
            sort.ascending,
        ).update()
        Unit
    }

    override suspend fun list(userId: UUID): List<UserStoryArc> = db.transaction {
        prepare(
            """
            select id, name, description, image_url, color, catalog_id, catalog_source, alias
            from user_story_arc where user_id = ? order by lower(name), created_at
            """.trimIndent(),
            userId,
        ).queryList(::asUserStoryArc)
    }

    override suspend fun insert(
        userId: UUID,
        arcId: UUID,
        draft: UserStoryArcDraft,
    ): SaveArcResult = db.transaction {
        // The unique indexes turn a second copy of a catalog arc, or a second arc of the user's own
        // with the same name, into no row at all rather than an error.
        val inserted = prepare(
            """
            insert into user_story_arc (id, user_id, name, description, image_url, color, catalog_id, catalog_source, alias)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?)
            on conflict do nothing
            """.trimIndent(),
            arcId,
            userId,
            draft.name,
            draft.description,
            draft.imageUrl,
            draft.color?.name,
            draft.catalogId?.value,
            catalogSource(draft),
            draft.alias,
        ).update()
        if (inserted == 0) return@transaction SaveArcResult.Clash
        // Saved again by hand: the comics may put it back on the list from now on.
        draft.catalogId?.let { undismiss(userId, it) }
        SaveArcResult.Saved(asUserStoryArc(arcId, draft))
    }

    override suspend fun update(
        userId: UUID,
        arcId: UUID,
        draft: UserStoryArcDraft,
    ): SaveArcResult = db.transaction {
        val isUsers = prepare("select 1 from user_story_arc where id = ? and user_id = ? for update", arcId, userId).querySingle { true } ?: false
        if (!isUsers) return@transaction SaveArcResult.NotFound
        if (clashes(userId, arcId, draft)) return@transaction SaveArcResult.Clash
        prepare(
            """
            update user_story_arc set name = ?, description = ?, image_url = ?, color = ?, catalog_id = ?, catalog_source = ?, alias = ?
            where id = ? and user_id = ?
            """.trimIndent(),
            draft.name,
            draft.description,
            draft.imageUrl,
            draft.color?.name,
            draft.catalogId?.value,
            catalogSource(draft),
            draft.alias,
            arcId,
            userId,
        ).update()
        SaveArcResult.Saved(asUserStoryArc(arcId, draft))
    }

    /** Another arc on the list is the same catalog arc, or one of the user's own with the same name. */
    private fun Connection.clashes(
        userId: UUID,
        arcId: UUID,
        draft: UserStoryArcDraft,
    ): Boolean {
        val catalogId = draft.catalogId
        val query = if (catalogId != null) {
            prepare(
                "select 1 from user_story_arc where user_id = ? and id <> ? and catalog_source = ? and catalog_id = ?",
                userId,
                arcId,
                catalogId.source.value,
                catalogId.value,
            )
        } else {
            prepare("select 1 from user_story_arc where user_id = ? and id <> ? and catalog_id is null and lower(name) = lower(?)", userId, arcId, draft.name)
        }
        return query.querySingle { true } ?: false
    }

    override suspend fun delete(
        userId: UUID,
        arcId: UUID,
    ): Boolean = db.transaction {
        val deleted = prepare("delete from user_story_arc where id = ? and user_id = ? returning catalog_id, catalog_source", arcId, userId)
            .queryList { rs -> rs.getLong("catalog_id").takeUnless { rs.wasNull() }?.let { StoryArcId.of(it, rs.getString("catalog_source")) } }
        deleted.firstOrNull()?.let { catalogId ->
            prepare(
                "insert into dismissed_story_arc (user_id, catalog_source, catalog_id) values (?, ?, ?) on conflict do nothing",
                userId,
                catalogId.source.value,
                catalogId.value,
            ).update()
        }
        deleted.isNotEmpty()
    }

    override suspend fun addCatalogArcs(
        userId: UUID,
        arcs: Collection<StoryArcRef>,
    ): Int {
        val unique = arcs.distinctBy { it.id }
        if (unique.isEmpty()) return 0
        return db.transaction {
            // The unique index on (user_id, catalog_source, catalog_id) skips arcs already on the list.
            prepare(
                """
                insert into user_story_arc (id, user_id, name, catalog_id, catalog_source)
                select a.id, ?, a.name, a.catalog_id, a.catalog_source
                from unnest(?, ?, ?, ?) as a(id, name, catalog_id, catalog_source)
                where not exists (
                    select 1 from dismissed_story_arc d
                    where d.user_id = ? and d.catalog_source = a.catalog_source and d.catalog_id = a.catalog_id
                )
                on conflict do nothing
                """.trimIndent(),
                userId,
                createArrayOf("uuid", unique.map { UUID.randomUUID() }.toTypedArray()),
                createArrayOf("text", unique.map { it.name }.toTypedArray()),
                createArrayOf("int8", unique.map { it.id.value }.toTypedArray()),
                createArrayOf("text", unique.map { it.id.source.value }.toTypedArray()),
                userId,
            ).update()
        }
    }

    override suspend fun attach(
        userId: UUID,
        arcId: UUID,
        entryIds: List<UUID>,
    ): Boolean = db.transaction {
        if (!isUsers(userId, arcId)) return@transaction false
        // Only the user's own comics; ones already attached stay as they are.
        prepare(
            """
            insert into entry_story_arc (entry_id, arc_id)
            select e.id, ? from collection_entry e where e.user_id = ? and e.id = any(?)
            on conflict do nothing
            """.trimIndent(),
            arcId,
            userId,
            createArrayOf("uuid", entryIds.toTypedArray()),
        ).update()
        true
    }

    override suspend fun detach(
        userId: UUID,
        arcId: UUID,
        entryId: UUID,
    ): Boolean = db.transaction {
        if (!isUsers(userId, arcId)) return@transaction false
        prepare("delete from entry_story_arc where arc_id = ? and entry_id = ?", arcId, entryId).update()
        true
    }

    override suspend fun catalogArcsOutside(source: IntegrationId): List<SavedCatalogArc> = db.transaction {
        prepare(
            "select id, name, catalog_id, catalog_source from user_story_arc where catalog_id is not null and catalog_source <> ? order by created_at",
            source.value,
        ).queryList { rs ->
            SavedCatalogArc(rs.getObject("id", UUID::class.java), rs.getString("name"), StoryArcId.of(rs.getLong("catalog_id"), rs.getString("catalog_source")))
        }
    }

    override suspend fun relink(
        arcId: UUID,
        catalogId: StoryArcId,
    ): Boolean = db.transaction {
        prepare(
            """
            update user_story_arc a set catalog_id = ?, catalog_source = ?
            where a.id = ? and not exists (
                select 1 from user_story_arc o where o.user_id = a.user_id and o.catalog_source = ? and o.catalog_id = ?
            )
            """.trimIndent(),
            catalogId.value,
            catalogId.source.value,
            arcId,
            catalogId.source.value,
            catalogId.value,
        ).update() == 1
    }

    private fun Connection.undismiss(
        userId: UUID,
        catalogId: StoryArcId,
    ) = prepare(
        "delete from dismissed_story_arc where user_id = ? and catalog_source = ? and catalog_id = ?",
        userId,
        catalogId.source.value,
        catalogId.value,
    ).update()

    /** Arcs of the user's own have no catalog; the column still needs a value, and it's never read for them. */
    private fun catalogSource(draft: UserStoryArcDraft): String = (draft.catalogId?.source ?: IntegrationId.METRON).value

    private fun Connection.isUsers(
        userId: UUID,
        arcId: UUID,
    ): Boolean = prepare("select 1 from user_story_arc where id = ? and user_id = ?", arcId, userId).querySingle { true } ?: false

    private fun asUserStoryArc(rs: ResultSet) = UserStoryArc(
        id = UserStoryArcId(rs.getObject("id", UUID::class.java).toString()),
        name = rs.getString("name"),
        description = rs.getString("description"),
        imageUrl = rs.getString("image_url"),
        color = asColor(rs.getString("color")),
        catalogId = rs.getLong("catalog_id").takeUnless { rs.wasNull() }?.let { StoryArcId.of(it, rs.getString("catalog_source")) },
        alias = rs.getString("alias"),
    )

    private fun asUserStoryArc(
        arcId: UUID,
        draft: UserStoryArcDraft,
    ) = UserStoryArc(UserStoryArcId(arcId.toString()), draft.name, draft.description, draft.imageUrl, draft.color, draft.catalogId, draft.alias)
}

/** The colour saved in a user_story_arc or entry row; null for none. */
internal fun asColor(name: String?): UserStoryArcColor? = UserStoryArcColor.entries.firstOrNull { it.name == name }
