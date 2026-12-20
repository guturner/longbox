package com.guturner.longbox.server.collecting.persistence

import com.guturner.longbox.contract.collecting.dtos.ComicBookDto
import com.guturner.longbox.contract.collecting.mappers.ComicBookMapper
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookAlias
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.constants.UserStoryArcColor
import com.guturner.longbox.domain.tagging.entities.UserStoryArcRef
import com.guturner.longbox.server.collecting.mappers.ComicBookCollectionEntryMapper.asComicBookCollectionEntry
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.common.prepare
import com.guturner.longbox.server.common.queryList
import com.guturner.longbox.server.common.querySingle
import com.guturner.longbox.server.common.update
import kotlinx.serialization.json.Json
import java.sql.Connection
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
     */
    suspend fun insertPending(
        userId: UUID,
        code: String,
        addedAt: Instant,
        clientMutationId: String?,
        mergeSameCode: Boolean = true,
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

/**
 * Every query that touches a user's data takes the authenticated user id and filters on it,
 * which is the server-side object-level authorization check (OWASP API1:2023).
 */
class JdbcCollectionStore(
    private val db: Database,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : ComicBookCollectionStore {

    override suspend fun list(userId: UUID): List<ComicBookCollectionEntry> = db.transaction {
        val arcs = attachedStoryArcs(userId)
        prepare(
            """
            select e.id, e.scanned_code, e.status, e.owned_cover_name, e.added_at, e.copy_count, e.linked_by_hand,
                   e.container_id, c.name as container_name, i.payload::text as payload,
                   a.title_alias, a.issue_number_alias
            from collection_entry e
            left join catalog_issue i on i.id = e.issue_id
            left join comic_book_alias a on a.user_id = e.user_id and a.issue_id = e.issue_id
            left join container c on c.id = e.container_id
            where e.user_id = ?
            order by e.added_at
            """.trimIndent(),
            userId,
        ).queryList { asComicBookCollectionEntry(json, it) }
            .map { entry -> arcs[entry.id.value]?.let { entry.copy(userStoryArcs = it) } ?: entry }
    }

    override suspend fun collectedComicBooks(): List<ComicBook> = db.transaction {
        prepare(
            """
            select i.payload::text as payload
            from catalog_issue i
            where exists (select 1 from collection_entry e where e.issue_id = i.id)
            order by i.id
            """.trimIndent(),
        ).queryList { rs -> ComicBookMapper.asComicBook(json.decodeFromString(ComicBookDto.serializer(), rs.getString("payload"))) }
    }

    /** The arcs from the user's list attached to each of their comics, by name (FEAT-33), keyed by entry id. */
    private fun Connection.attachedStoryArcs(userId: UUID): Map<String, List<UserStoryArcRef>> = prepare(
        """
        select ea.entry_id, a.id, a.name, a.color, a.catalog_id, a.catalog_source
        from entry_story_arc ea
        join user_story_arc a on a.id = ea.arc_id
        where a.user_id = ?
        order by lower(a.name), a.created_at
        """.trimIndent(),
        userId,
    ).queryList { rs ->
        rs.getObject("entry_id", UUID::class.java).toString() to UserStoryArcRef(
            id = UserStoryArcId(rs.getObject("id", UUID::class.java).toString()),
            name = rs.getString("name"),
            color = UserStoryArcColor.entries.firstOrNull { it.name == rs.getString("color") },
            catalogId = rs.getLong("catalog_id").takeUnless { rs.wasNull() }?.let { StoryArcId.of(it, rs.getString("catalog_source")) },
        )
    }.groupBy({ it.first }, { it.second })

    override suspend fun find(
        userId: UUID,
        entryId: UUID,
    ): ComicBookCollectionEntry? = db.transaction {
        prepare(
            """
            select e.id, e.scanned_code, e.status, e.owned_cover_name, e.added_at, e.copy_count, e.linked_by_hand,
                   e.container_id, c.name as container_name, i.payload::text as payload,
                   a.title_alias, a.issue_number_alias
            from collection_entry e
            left join catalog_issue i on i.id = e.issue_id
            left join comic_book_alias a on a.user_id = e.user_id and a.issue_id = e.issue_id
            left join container c on c.id = e.container_id
            where e.user_id = ? and e.id = ?
            """.trimIndent(),
            userId,
            entryId,
        ).querySingle { asComicBookCollectionEntry(json, it) }
    }

    override suspend fun copiesOf(
        userId: UUID,
        issueId: Long,
    ): List<ComicBookCollectionEntry> = db.transaction {
        prepare(
            """
            select e.id, e.scanned_code, e.status, e.owned_cover_name, e.added_at, e.copy_count, e.linked_by_hand,
                   e.container_id, c.name as container_name, i.payload::text as payload,
                   a.title_alias, a.issue_number_alias
            from collection_entry e
            left join catalog_issue i on i.id = e.issue_id
            left join comic_book_alias a on a.user_id = e.user_id and a.issue_id = e.issue_id
            left join container c on c.id = e.container_id
            where e.user_id = ? and e.issue_id = ?
            order by e.added_at
            """.trimIndent(),
            userId,
            issueId,
        ).queryList { asComicBookCollectionEntry(json, it) }
    }

    override suspend fun saveAlias(
        userId: UUID,
        issueId: Long,
        alias: ComicBookAlias,
    ) = db.transaction {
        if (alias.isEmpty) {
            prepare("delete from comic_book_alias where user_id = ? and issue_id = ?", userId, issueId).update()
        } else {
            prepare(
                """
                insert into comic_book_alias (user_id, issue_id, title_alias, issue_number_alias) values (?, ?, ?, ?)
                on conflict (user_id, issue_id) do update
                    set title_alias = excluded.title_alias, issue_number_alias = excluded.issue_number_alias, updated_at = now()
                """.trimIndent(),
                userId,
                issueId,
                alias.title,
                alias.issueNumber,
            ).update()
        }
        Unit
    }

    /**
     * Idempotent on (user, clientMutationId): a replayed offline scan returns the id of the entry
     * created the first time instead of inserting a duplicate.
     * De-dupe on (user, scanned_code):
     *  - LOOKUP_FAILED entry: reset to PENDING (attempts = 0) so the ScanWorker retries. Also
     *    deletes any negative cache row in catalog_upc for this UPC prefix so Metron is queried
     *    fresh rather than returning a cached "not found" for up to 12 hours.
     *  - Resolved or already-pending entry: increments copy_count.
     * Returns (entryId, isCopyIncrement). isCopyIncrement is false for LOOKUP_FAILED resets
     * so the caller wakes the ScanWorker just like a brand-new scan.
     */
    override suspend fun insertPending(
        userId: UUID,
        code: String,
        addedAt: Instant,
        clientMutationId: String?,
        mergeSameCode: Boolean,
    ): Pair<UUID, Boolean> = db.transaction {
        if (clientMutationId != null) {
            prepare("select id from collection_entry where user_id = ? and client_mutation_id = ?", userId, clientMutationId)
                .querySingle { it.getObject("id", UUID::class.java) }
                ?.let { return@transaction it to false }
        }
        val existing = if (!mergeSameCode) {
            null
        } else {
            prepare(
                "select id, status from collection_entry where user_id = ? and scanned_code = ?",
                userId,
                code,
            ).querySingle { it.getObject("id", UUID::class.java) to it.getString("status") }
        }
        if (existing != null) {
            val (existingId, existingStatus) = existing
            if (existingStatus == "LOOKUP_FAILED") {
                // Reset so the ScanWorker picks it up again on the next poll.
                prepare(
                    "update collection_entry set status = 'PENDING', attempts = 0, next_attempt_at = now() where id = ?",
                    existingId,
                ).update()
                // Clear any negative cache for every variant of this series UPC so Metron is
                // queried fresh (not served a 12h-stale "not found" result).
                prepare(
                    "delete from catalog_upc where code like ? and issue_id is null",
                    code.take(12) + "%",
                ).update()
                return@transaction existingId to false
            }
            prepare("update collection_entry set copy_count = copy_count + 1 where id = ?", existingId).update()
            return@transaction existingId to true
        }
        val id = UUID.randomUUID()
        prepare(
            """
            insert into collection_entry (id, user_id, scanned_code, status, added_at, next_attempt_at, client_mutation_id)
            values (?, ?, ?, 'PENDING', ?, now(), ?)
            """.trimIndent(),
            id,
            userId,
            code,
            addedAt,
            clientMutationId,
        ).update()
        id to false
    }

    override suspend fun ping(): Boolean = runCatching {
        db.transaction { prepare("select 1").querySingle { it.getInt(1) } == 1 }
    }.getOrDefault(false)

    /** Returns false when the entry doesn't exist *for this user* (no information leak about other users). */
    override suspend fun delete(
        userId: UUID,
        entryId: UUID,
    ): Boolean = db.transaction {
        prepare("delete from collection_entry where user_id = ? and id = ?", userId, entryId).update() == 1
    }

    override suspend fun countToday(
        userId: UUID,
        since: Instant,
    ): Int = db.transaction {
        prepare("select count(*) from collection_entry where user_id = ? and added_at >= ?", userId, since)
            .querySingle { it.getInt(1) } ?: 0
    }

    /** Claims the next scan due for lookup. SKIP LOCKED lets several workers run safely. */
    override suspend fun claimNextDue(
        now: Instant,
        maxNotFoundRetries: Int,
    ): QueuedScan? = db.transaction {
        prepare(
            """
            select id, user_id, scanned_code, attempts, status from collection_entry
            where next_attempt_at <= ?
              and (status = 'PENDING' or (status = 'LOOKUP_FAILED' and attempts < ?))
            order by next_attempt_at
            limit 1
            for update skip locked
            """.trimIndent(),
            now,
            maxNotFoundRetries,
        ).querySingle { rs ->
            QueuedScan(
                entryId = rs.getObject("id", UUID::class.java),
                userId = rs.getObject("user_id", UUID::class.java),
                code = rs.getString("scanned_code"),
                attempts = rs.getInt("attempts"),
                state = ComicBookCollectionEntryLifecycleState.valueOf(rs.getString("status")),
            )
        }?.also { scan ->
            // Push it out a little so a crashed worker doesn't leave it claimed forever.
            prepare("update collection_entry set next_attempt_at = ? where id = ?", now.plusSeconds(120), scan.entryId).update()
        }
    }

    override suspend fun markResolved(
        entryId: UUID,
        issueId: Long,
        ownedCoverName: String?,
        linkedByHand: Boolean,
    ) = db.transaction {
        // Filed by where it already sits: scanning straight into a box assigns the box before the lookup.
        prepare(
            """
            update collection_entry e
            set status = $FILED_STATUS,
                issue_id = ?, owned_cover_name = ?, linked_by_hand = ?, attempts = attempts + 1
            where e.id = ?
            """.trimIndent(),
            issueId,
            ownedCoverName,
            linkedByHand,
            entryId,
        ).update()
        Unit
    }

    override suspend fun barcodeLink(
        userId: UUID,
        code: String,
    ): BarcodeLink? = db.transaction {
        prepare("select issue_id, owned_cover_name from barcode_link where user_id = ? and code = ?", userId, code)
            .querySingle { rs -> BarcodeLink(rs.getLong("issue_id"), rs.getString("owned_cover_name")) }
    }

    override suspend fun linkByHand(
        userId: UUID,
        entryId: UUID,
        issueId: Long,
        ownedCoverName: String?,
        everyCopy: Boolean,
    ): List<UUID>? = db.transaction {
        val code = scannedCode(userId, entryId) ?: return@transaction null
        if (!everyCopy) {
            return@transaction prepare(
                """
                update collection_entry e
                set status = $FILED_STATUS, issue_id = ?, owned_cover_name = ?, linked_by_hand = true
                where e.id = ? and e.user_id = ?
                returning e.id
                """.trimIndent(),
                issueId,
                ownedCoverName,
                entryId,
                userId,
            ).queryList { it.getObject("id", UUID::class.java) }
        }
        prepare(
            """
            insert into barcode_link (user_id, code, issue_id, owned_cover_name) values (?, ?, ?, ?)
            on conflict (user_id, code) do update
                set issue_id = excluded.issue_id, owned_cover_name = excluded.owned_cover_name, created_at = now()
            """.trimIndent(),
            userId,
            code,
            issueId,
            ownedCoverName,
        ).update()
        // Copies the catalog matched itself are left alone: only unmatched ones, and earlier links, follow this one.
        prepare(
            """
            update collection_entry e
            set status = $FILED_STATUS, issue_id = ?, owned_cover_name = ?, linked_by_hand = true
            where e.user_id = ? and e.scanned_code = ? and (e.issue_id is null or e.linked_by_hand)
            returning e.id
            """.trimIndent(),
            issueId,
            ownedCoverName,
            userId,
            code,
        ).queryList { it.getObject("id", UUID::class.java) }
    }

    override suspend fun unlinkByHand(
        userId: UUID,
        entryId: UUID,
        everyCopy: Boolean,
    ): List<UUID>? = db.transaction {
        val code = scannedCode(userId, entryId) ?: return@transaction null
        if (everyCopy) prepare("delete from barcode_link where user_id = ? and code = ?", userId, code).update()
        prepare(
            """
            update collection_entry
            set status = 'PENDING', issue_id = null, owned_cover_name = null, linked_by_hand = false,
                attempts = 0, next_attempt_at = now()
            where user_id = ? and scanned_code = ? and linked_by_hand and (? or id = ?)
            returning id
            """.trimIndent(),
            userId,
            code,
            everyCopy,
            entryId,
        ).queryList { it.getObject("id", UUID::class.java) }
    }

    private fun Connection.scannedCode(
        userId: UUID,
        entryId: UUID,
    ): String? = prepare("select scanned_code from collection_entry where id = ? and user_id = ?", entryId, userId)
        .querySingle { it.getString("scanned_code") }

    override suspend fun markNotFound(
        entryId: UUID,
        retryAt: Instant,
    ) = db.transaction {
        prepare(
            "update collection_entry set status = 'LOOKUP_FAILED', attempts = attempts + 1, next_attempt_at = ? where id = ?",
            retryAt,
            entryId,
        ).update()
        Unit
    }

    override suspend fun reschedule(
        entryId: UUID,
        retryAt: Instant,
        countAttempt: Boolean,
    ) = db.transaction {
        prepare(
            "update collection_entry set next_attempt_at = ?, attempts = attempts + ? where id = ?",
            retryAt,
            if (countAttempt) 1 else 0,
            entryId,
        ).update()
        Unit
    }
}

/** A copy filed once its comic is known: in its box if it's in one, else on a stack. */
private const val FILED_STATUS =
    "case when exists (select 1 from container c where c.id = e.container_id and c.kind <> 'STACK') then 'IN_BOX' else 'IN_STACK' end"
