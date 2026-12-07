package com.guturner.longbox.server.tagging.persistence

import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.constants.UserStoryArcColor
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.common.prepare
import com.guturner.longbox.server.common.queryList
import com.guturner.longbox.server.common.querySingle
import com.guturner.longbox.server.common.update
import java.sql.Connection
import java.sql.ResultSet
import java.util.UUID

/** The account's list of story arcs, and which comics each is attached to (FEAT-33). */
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

    /** False when the arc isn't the user's. */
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
}

/** What came of saving an arc. */
sealed interface SaveArcResult {
    data class Saved(val arc: UserStoryArc) : SaveArcResult

    /** The same Metron arc, or an arc of the user's own with the same name, is already on the list. */
    data object Clash : SaveArcResult

    /** The arc to change isn't the user's. */
    data object NotFound : SaveArcResult
}

class JdbcUserStoryArcStore(private val db: Database) : UserStoryArcStore {

    override suspend fun list(userId: UUID): List<UserStoryArc> = db.transaction {
        prepare(
            "select id, name, description, image_url, color, catalog_id from user_story_arc where user_id = ? order by lower(name), created_at",
            userId,
        ).queryList(::asUserStoryArc)
    }

    override suspend fun insert(
        userId: UUID,
        arcId: UUID,
        draft: UserStoryArcDraft,
    ): SaveArcResult = db.transaction {
        // The unique indexes turn a second copy of a Metron arc, or a second arc of the user's own
        // with the same name, into no row at all rather than an error.
        val inserted = prepare(
            """
            insert into user_story_arc (id, user_id, name, description, image_url, color, catalog_id)
            values (?, ?, ?, ?, ?, ?, ?)
            on conflict do nothing
            """.trimIndent(),
            arcId,
            userId,
            draft.name,
            draft.description,
            draft.imageUrl,
            draft.color?.name,
            draft.catalogId?.value,
        ).update()
        if (inserted == 0) SaveArcResult.Clash else SaveArcResult.Saved(asUserStoryArc(arcId, draft))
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
            "update user_story_arc set name = ?, description = ?, image_url = ?, color = ?, catalog_id = ? where id = ? and user_id = ?",
            draft.name,
            draft.description,
            draft.imageUrl,
            draft.color?.name,
            draft.catalogId?.value,
            arcId,
            userId,
        ).update()
        SaveArcResult.Saved(asUserStoryArc(arcId, draft))
    }

    /** Another arc on the list is the same Metron arc, or one of the user's own with the same name. */
    private fun Connection.clashes(
        userId: UUID,
        arcId: UUID,
        draft: UserStoryArcDraft,
    ): Boolean {
        val catalogId = draft.catalogId
        val query = if (catalogId != null) {
            prepare("select 1 from user_story_arc where user_id = ? and id <> ? and catalog_id = ?", userId, arcId, catalogId.value)
        } else {
            prepare("select 1 from user_story_arc where user_id = ? and id <> ? and catalog_id is null and lower(name) = lower(?)", userId, arcId, draft.name)
        }
        return query.querySingle { true } ?: false
    }

    override suspend fun delete(
        userId: UUID,
        arcId: UUID,
    ): Boolean = db.transaction {
        prepare("delete from user_story_arc where id = ? and user_id = ?", arcId, userId).update() == 1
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
        catalogId = rs.getLong("catalog_id").takeUnless { rs.wasNull() }?.let(::StoryArcId),
    )

    private fun asUserStoryArc(
        arcId: UUID,
        draft: UserStoryArcDraft,
    ) = UserStoryArc(UserStoryArcId(arcId.toString()), draft.name, draft.description, draft.imageUrl, draft.color, draft.catalogId)
}

/** The colour saved in a user_story_arc or entry row; null for none. */
internal fun asColor(name: String?): UserStoryArcColor? = UserStoryArcColor.entries.firstOrNull { it.name == name }
