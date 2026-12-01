package com.guturner.longbox.server.persistence

import com.guturner.longbox.contract.ComicDto
import com.guturner.longbox.contract.ContractMapper
import com.guturner.longbox.domain.model.CollectionEntry
import com.guturner.longbox.domain.model.ContainerId
import com.guturner.longbox.domain.model.EntryId
import com.guturner.longbox.domain.model.EntryState
import kotlinx.serialization.json.Json
import java.sql.ResultSet
import java.time.Instant
import java.util.UUID

data class QueuedScan(val entryId: UUID, val code: String, val attempts: Int, val state: EntryState)

interface CollectionStore {
    suspend fun list(userId: UUID): List<CollectionEntry>
    suspend fun find(userId: UUID, entryId: UUID): CollectionEntry?
    /**
     * Returns (entryId, isCopyIncrement). isCopyIncrement is true when the same code was
     * already in the collection and the copy_count was bumped rather than a new row inserted.
     */
    suspend fun insertPending(userId: UUID, code: String, addedAt: Instant, clientMutationId: String?): Pair<UUID, Boolean>
    suspend fun ping(): Boolean
    suspend fun delete(userId: UUID, entryId: UUID): Boolean
    suspend fun countToday(userId: UUID, since: Instant): Int
    suspend fun claimNextDue(now: Instant, maxNotFoundRetries: Int): QueuedScan?
    suspend fun markResolved(entryId: UUID, issueId: Long, ownedCoverName: String?)
    suspend fun markNotFound(entryId: UUID, retryAt: Instant)
    suspend fun reschedule(entryId: UUID, retryAt: Instant, countAttempt: Boolean)
}

/**
 * Every query that touches a user's data takes the authenticated user id and filters on it,
 * which is the server-side object-level authorization check (OWASP API1:2023).
 */
class JdbcCollectionStore(
    private val db: Database,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : CollectionStore {

    override suspend fun list(userId: UUID): List<CollectionEntry> = db.transaction {
        prepare(
            """
            select e.id, e.scanned_code, e.status, e.owned_cover_name, e.added_at, e.copy_count,
                   e.container_id, c.name as container_name, i.payload::text as payload
            from collection_entry e
            left join catalog_issue i on i.id = e.issue_id
            left join container c on c.id = e.container_id
            where e.user_id = ?
            order by e.added_at
            """.trimIndent(),
            userId,
        ).queryList(::asEntry)
    }

    override suspend fun find(userId: UUID, entryId: UUID): CollectionEntry? = db.transaction {
        prepare(
            """
            select e.id, e.scanned_code, e.status, e.owned_cover_name, e.added_at, e.copy_count,
                   e.container_id, c.name as container_name, i.payload::text as payload
            from collection_entry e
            left join catalog_issue i on i.id = e.issue_id
            left join container c on c.id = e.container_id
            where e.user_id = ? and e.id = ?
            """.trimIndent(),
            userId, entryId,
        ).querySingle(::asEntry)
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
    override suspend fun insertPending(userId: UUID, code: String, addedAt: Instant, clientMutationId: String?): Pair<UUID, Boolean> = db.transaction {
        if (clientMutationId != null) {
            prepare("select id from collection_entry where user_id = ? and client_mutation_id = ?", userId, clientMutationId)
                .querySingle { it.getObject("id", UUID::class.java) }
                ?.let { return@transaction it to false }
        }
        val existing = prepare(
            "select id, status from collection_entry where user_id = ? and scanned_code = ?", userId, code,
        ).querySingle { it.getObject("id", UUID::class.java) to it.getString("status") }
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
            id, userId, code, addedAt, clientMutationId,
        ).update()
        id to false
    }

    override suspend fun ping(): Boolean = runCatching {
        db.transaction { prepare("select 1").querySingle { it.getInt(1) } == 1 }
    }.getOrDefault(false)

    /** Returns false when the entry doesn't exist *for this user* (no information leak about other users). */
    override suspend fun delete(userId: UUID, entryId: UUID): Boolean = db.transaction {
        prepare("delete from collection_entry where user_id = ? and id = ?", userId, entryId).update() == 1
    }

    override suspend fun countToday(userId: UUID, since: Instant): Int = db.transaction {
        prepare("select count(*) from collection_entry where user_id = ? and added_at >= ?", userId, since)
            .querySingle { it.getInt(1) } ?: 0
    }

    /** Claims the next scan due for lookup. SKIP LOCKED lets several workers run safely. */
    override suspend fun claimNextDue(now: Instant, maxNotFoundRetries: Int): QueuedScan? = db.transaction {
        prepare(
            """
            select id, scanned_code, attempts, status from collection_entry
            where next_attempt_at <= ?
              and (status = 'PENDING' or (status = 'LOOKUP_FAILED' and attempts < ?))
            order by next_attempt_at
            limit 1
            for update skip locked
            """.trimIndent(),
            now, maxNotFoundRetries,
        ).querySingle { rs ->
            QueuedScan(
                entryId = rs.getObject("id", UUID::class.java),
                code = rs.getString("scanned_code"),
                attempts = rs.getInt("attempts"),
                state = EntryState.valueOf(rs.getString("status")),
            )
        }?.also { scan ->
            // Push it out a little so a crashed worker doesn't leave it claimed forever.
            prepare("update collection_entry set next_attempt_at = ? where id = ?", now.plusSeconds(120), scan.entryId).update()
        }
    }

    override suspend fun markResolved(entryId: UUID, issueId: Long, ownedCoverName: String?) = db.transaction {
        prepare(
            "update collection_entry set status = 'IN_STACK', issue_id = ?, owned_cover_name = ?, attempts = attempts + 1 where id = ?",
            issueId, ownedCoverName, entryId,
        ).update(); Unit
    }

    override suspend fun markNotFound(entryId: UUID, retryAt: Instant) = db.transaction {
        prepare(
            "update collection_entry set status = 'LOOKUP_FAILED', attempts = attempts + 1, next_attempt_at = ? where id = ?",
            retryAt, entryId,
        ).update(); Unit
    }

    override suspend fun reschedule(entryId: UUID, retryAt: Instant, countAttempt: Boolean) = db.transaction {
        prepare(
            "update collection_entry set next_attempt_at = ?, attempts = attempts + ? where id = ?",
            retryAt, if (countAttempt) 1 else 0, entryId,
        ).update(); Unit
    }

    private fun asEntry(rs: ResultSet): CollectionEntry = CollectionEntry(
        id = EntryId(rs.getObject("id", UUID::class.java).toString()),
        scannedCode = rs.getString("scanned_code"),
        state = EntryState.valueOf(rs.getString("status")),
        comic = rs.getString("payload")?.let { ContractMapper.asComic(json.decodeFromString(ComicDto.serializer(), it)) },
        ownedCoverName = rs.getString("owned_cover_name"),
        addedAtEpochMillis = rs.instant("added_at")!!.toEpochMilli(),
        copyCount = rs.getInt("copy_count"),
        containerId = rs.getString("container_id")?.let { ContainerId(it) },
        containerName = rs.getString("container_name"),
    )
}
