package com.guturner.longbox.server.pulling.persistence

import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.pulling.constants.PullListMarkKind
import com.guturner.longbox.domain.pulling.entities.PullList
import com.guturner.longbox.domain.pulling.entities.PullListChange
import com.guturner.longbox.domain.pulling.entities.PullListMark
import com.guturner.longbox.domain.pulling.entities.key
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.common.prepare
import com.guturner.longbox.server.common.queryList
import com.guturner.longbox.server.common.update
import com.guturner.longbox.server.pulling.ports.PullListStore
import kotlinx.serialization.json.Json
import java.sql.Connection
import java.time.LocalDate
import java.util.UUID

class JdbcPullListStore(private val db: Database) : PullListStore {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun load(userId: UUID): PullList = db.transaction { read(userId) }

    override suspend fun apply(
        userId: UUID,
        changes: List<PullListChange>,
        keepMarksFrom: LocalDate,
    ): PullList = db.transaction {
        changes.forEach { change -> applyChange(userId, change) }
        prepare("delete from pull_list_mark where user_id = ? and week_start < ?", userId, keepMarksFrom).update()
        read(userId)
    }

    private fun Connection.applyChange(
        userId: UUID,
        change: PullListChange,
    ) {
        when (change) {
            // A replaced entry keeps its place; clock_timestamp keeps a batch in the order it was added.
            is PullListChange.AddEntry -> prepare(
                """
                insert into pull_list_entry (user_id, entry_key, entry, created_at) values (?, ?, ?, clock_timestamp())
                on conflict (user_id, entry_key) do update set entry = excluded.entry
                """.trimIndent(),
                userId,
                change.entry.key,
                json.encodeToString(PullListEntryRecord.serializer(), change.entry.asRecord()),
            ).update()

            is PullListChange.RemoveEntry ->
                prepare("delete from pull_list_entry where user_id = ? and entry_key = ?", userId, change.entry.key).update()

            is PullListChange.Mark -> {
                val mark = change.mark
                val sql = if (change.marked) {
                    "insert into pull_list_mark (user_id, week_start, comic_book_id, kind) values (?, ?, ?, ?) on conflict do nothing"
                } else {
                    "delete from pull_list_mark where user_id = ? and week_start = ? and comic_book_id = ? and kind = ?"
                }
                prepare(sql, userId, mark.weekStart.let { LocalDate.of(it.year, it.month, it.day) }, mark.comicBookId.value, mark.kind.name).update()
            }
        }
    }

    private fun Connection.read(userId: UUID): PullList {
        val entries = prepare("select entry from pull_list_entry where user_id = ? order by created_at, entry_key", userId)
            .queryList { json.decodeFromString(PullListEntryRecord.serializer(), it.getString("entry")).asPullListEntry() }
        val marks = prepare(
            "select week_start, comic_book_id, kind from pull_list_mark where user_id = ? order by week_start, comic_book_id, kind",
            userId,
        ).queryList {
            PullListMark(
                weekStart = it.getObject("week_start", LocalDate::class.java).let { date -> CalendarDate(date.year, date.monthValue, date.dayOfMonth) },
                comicBookId = ComicBookId(it.getLong("comic_book_id")),
                kind = PullListMarkKind.valueOf(it.getString("kind")),
            )
        }
        return PullList(entries, marks)
    }
}
