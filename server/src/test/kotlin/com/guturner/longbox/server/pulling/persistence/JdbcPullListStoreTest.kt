package com.guturner.longbox.server.pulling.persistence

import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.pulling.constants.PullListMarkKind
import com.guturner.longbox.domain.pulling.entities.PullListChange
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.PullListMark
import com.guturner.longbox.domain.pulling.entities.SeriesExclusion
import com.guturner.longbox.server.JdbcStores
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.common.prepare
import com.guturner.longbox.server.common.update
import com.guturner.longbox.server.pulling.ports.PullListStore
import com.guturner.longbox.server.pulling.ports.PullListStoreContract
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** [JdbcPullListStore] against a real, migrated Postgres: its contract, and what only a database can get wrong. Skipped when there is no database. */
class JdbcPullListStoreTest : PullListStoreContract<JdbcStores>(::JdbcStores) {

    private val db: Database get() = stores.db
    private val store: PullListStore get() = stores.pullLists
    private val owner: UUID get() = stores.owner

    private val keepAll = LocalDate.of(2000, 1, 1)

    private val dc = PullListEntry.ByPublisher("DC Comics")

    private val saga = PullListEntry.BySeries(ComicBookSeriesId(500), "Saga (2012)", "Image", fromIssue = "55")

    private val marvel = PullListEntry.ByPublisher("Marvel")

    @Test
    fun testAFailedBatchChangesNothing() = runTest {
        // Given
        store.apply(owner, listOf(PullListChange.AddEntry(dc)), keepAll)

        // When: the second change has a week past the last date Postgres can store
        val beyondPostgres = PullListMark(CalendarDate(6_000_000, 1, 1), ComicBookId(1), PullListMarkKind.PICKED_UP)
        assertFailsWith<Exception> {
            store.apply(owner, listOf(PullListChange.AddEntry(marvel), PullListChange.Mark(beyondPostgres, true)), keepAll)
        }

        // Then
        assertEquals(listOf<PullListEntry>(dc), store.load(owner).entries)
    }

    @Test
    fun testEntriesSavedInTheOldApiFormatStillLoad() = runTest {
        // Given: rows written before the store had its own format, as the API's JSON
        db.transaction {
            prepare(
                "insert into pull_list_entry (user_id, entry_key, entry, created_at) values (?, ?, ?, clock_timestamp())",
                owner,
                "publisher:DC Comics",
                """{"type":"publisher","name":"DC Comics","excludedSeries":[{"id":10,"name":"Batman (2016)"}]}""",
            ).update()
            prepare(
                "insert into pull_list_entry (user_id, entry_key, entry, created_at) values (?, ?, ?, clock_timestamp())",
                owner,
                "series:500:55:",
                """{"type":"series","id":500,"name":"Saga (2012)","publisherName":"Image","fromIssue":"55"}""",
            ).update()
        }

        // Then
        assertEquals(listOf(dc.copy(excludedSeries = listOf(SeriesExclusion(ComicBookSeriesId(10), "Batman (2016)"))), saga), store.load(owner).entries)
    }
}
