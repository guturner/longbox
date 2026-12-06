package com.guturner.longbox.server.pulling.persistence

import com.guturner.longbox.contract.pulling.dtos.PullListChangeDto
import com.guturner.longbox.contract.pulling.dtos.PullListEntryDto
import com.guturner.longbox.contract.pulling.dtos.PullListMarkDto
import com.guturner.longbox.contract.pulling.dtos.PullListMarkKind
import com.guturner.longbox.contract.pulling.dtos.PullListResponse
import com.guturner.longbox.contract.pulling.mappers.PullListMapper
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.common.prepare
import com.guturner.longbox.server.common.queryList
import com.guturner.longbox.server.common.update
import kotlinx.serialization.json.Json
import java.sql.Connection
import java.time.LocalDate
import java.util.UUID

interface PullListStore {
    /** The user's pull list: entries in the order they were first added, marks by week. */
    suspend fun load(userId: UUID): PullListResponse

    /**
     * Applies [changes] in order, all or nothing, and drops marks for weeks before [keepMarksFrom].
     * Returns the pull list as it now stands.
     */
    suspend fun apply(
        userId: UUID,
        changes: List<PullListChangeDto>,
        keepMarksFrom: LocalDate,
    ): PullListResponse
}

class JdbcPullListStore(private val db: Database) : PullListStore {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun load(userId: UUID): PullListResponse = db.transaction { read(userId) }

    override suspend fun apply(
        userId: UUID,
        changes: List<PullListChangeDto>,
        keepMarksFrom: LocalDate,
    ): PullListResponse = db.transaction {
        changes.forEach { change -> applyChange(userId, change) }
        prepare("delete from pull_list_mark where user_id = ? and week_start < ?", userId, keepMarksFrom).update()
        read(userId)
    }

    private fun Connection.applyChange(
        userId: UUID,
        change: PullListChangeDto,
    ) {
        when (change) {
            // A replaced entry keeps its place; clock_timestamp keeps a batch in the order it was added.
            is PullListChangeDto.AddEntry -> prepare(
                """
                insert into pull_list_entry (user_id, entry_key, entry, created_at) values (?, ?, ?, clock_timestamp())
                on conflict (user_id, entry_key) do update set entry = excluded.entry
                """.trimIndent(),
                userId,
                PullListMapper.keyOf(change.entry),
                json.encodeToString(PullListEntryDto.serializer(), change.entry),
            ).update()

            is PullListChangeDto.RemoveEntry ->
                prepare("delete from pull_list_entry where user_id = ? and entry_key = ?", userId, PullListMapper.keyOf(change.entry)).update()

            is PullListChangeDto.Mark -> {
                val mark = change.mark
                val sql = if (change.marked) {
                    "insert into pull_list_mark (user_id, week_start, comic_book_id, kind) values (?, ?, ?, ?) on conflict do nothing"
                } else {
                    "delete from pull_list_mark where user_id = ? and week_start = ? and comic_book_id = ? and kind = ?"
                }
                prepare(sql, userId, LocalDate.parse(mark.weekStart), mark.comicBookId, mark.kind.name).update()
            }
        }
    }

    private fun Connection.read(userId: UUID): PullListResponse {
        val entries = prepare("select entry from pull_list_entry where user_id = ? order by created_at, entry_key", userId)
            .queryList { json.decodeFromString(PullListEntryDto.serializer(), it.getString("entry")) }
        val marks = prepare(
            "select week_start, comic_book_id, kind from pull_list_mark where user_id = ? order by week_start, comic_book_id, kind",
            userId,
        ).queryList {
            PullListMarkDto(
                weekStart = it.getObject("week_start", LocalDate::class.java).toString(),
                comicBookId = it.getLong("comic_book_id"),
                kind = PullListMarkKind.valueOf(it.getString("kind")),
            )
        }
        return PullListResponse(entries, marks)
    }
}
