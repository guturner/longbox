package com.guturner.longbox.server.pulling.persistence

import com.guturner.longbox.contract.pulling.dtos.PullListChangeDto
import com.guturner.longbox.contract.pulling.dtos.PullListEntryDto
import com.guturner.longbox.contract.pulling.dtos.PullListMarkDto
import com.guturner.longbox.contract.pulling.dtos.PullListMarkKind
import com.guturner.longbox.contract.pulling.dtos.PullListResponse
import com.guturner.longbox.contract.pulling.dtos.SeriesExclusionDto
import com.guturner.longbox.server.TestDatabase
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.givenUser
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** [JdbcPullListStore] against a real, migrated Postgres. Skipped when Docker isn't running. */
class JdbcPullListStoreTest {

    private lateinit var db: Database
    private lateinit var store: JdbcPullListStore
    private lateinit var owner: UUID
    private lateinit var stranger: UUID

    private val keepAll = LocalDate.of(2000, 1, 1)
    private val dc = PullListEntryDto.Publisher("DC Comics")
    private val saga = PullListEntryDto.Series(500, "Saga (2012)", "Image", fromIssue = "55")
    private val marvel = PullListEntryDto.Publisher("Marvel")

    @BeforeTest
    fun setUp() {
        db = TestDatabase.clean()
        store = JdbcPullListStore(db)
        runBlocking {
            owner = db.givenUser("guy@example.com")
            stranger = db.givenUser("stranger@example.com")
        }
    }

    private fun mark(
        weekStart: String,
        comicBookId: Long,
        kind: PullListMarkKind = PullListMarkKind.PICKED_UP,
    ) = PullListMarkDto(weekStart, comicBookId, kind)

    @Test
    fun testANewAccountHasAnEmptyPullList() = runTest {
        // Then
        assertEquals(PullListResponse(), store.load(owner))
    }

    @Test
    fun testEntriesKeepTheOrderTheyWereAdded() = runTest {
        // When
        store.apply(owner, listOf(PullListChangeDto.AddEntry(saga), PullListChangeDto.AddEntry(marvel), PullListChangeDto.AddEntry(dc)), keepAll)

        // Then
        assertEquals(listOf(saga, marvel, dc), store.load(owner).entries)
    }

    @Test
    fun testAddingAnEntryWithTheSameKeyReplacesItInPlace() = runTest {
        // Given
        store.apply(owner, listOf(PullListChangeDto.AddEntry(dc), PullListChangeDto.AddEntry(marvel)), keepAll)
        val dcWithoutBatman = dc.copy(excludedSeries = listOf(SeriesExclusionDto(10, "Batman (2016)")))

        // When
        val result = store.apply(owner, listOf(PullListChangeDto.AddEntry(dcWithoutBatman)), keepAll)

        // Then
        assertEquals(listOf<PullListEntryDto>(dcWithoutBatman, marvel), result.entries)
    }

    @Test
    fun testRemovingAnEntryMatchesByKey() = runTest {
        // Given
        store.apply(owner, listOf(PullListChangeDto.AddEntry(saga), PullListChangeDto.AddEntry(dc)), keepAll)

        // When: the device's copy of the series has a stale name; the key is the same
        val result = store.apply(owner, listOf(PullListChangeDto.RemoveEntry(saga.copy(name = "Saga"))), keepAll)

        // Then
        assertEquals(listOf<PullListEntryDto>(dc), result.entries)
    }

    @Test
    fun testMarksAreSetAndClearedIdempotently() = runTest {
        // Given
        val picked = mark("2024-10-02", 7)
        val skipped = mark("2024-10-02", 8, PullListMarkKind.SKIPPED)

        // When: set twice, cleared once, cleared again
        store.apply(owner, listOf(PullListChangeDto.Mark(picked, true), PullListChangeDto.Mark(picked, true), PullListChangeDto.Mark(skipped, true)), keepAll)
        val result = store.apply(owner, listOf(PullListChangeDto.Mark(picked, false), PullListChangeDto.Mark(picked, false)), keepAll)

        // Then
        assertEquals(listOf(skipped), result.marks)
    }

    @Test
    fun testMarksBeforeTheCutoffAreDropped() = runTest {
        // Given
        store.apply(owner, listOf(PullListChangeDto.Mark(mark("2024-08-07", 1), true), PullListChangeDto.Mark(mark("2024-08-14", 2), true)), keepAll)

        // When
        val result = store.apply(owner, emptyList(), keepMarksFrom = LocalDate.of(2024, 8, 14))

        // Then
        assertEquals(listOf(mark("2024-08-14", 2)), result.marks)
    }

    @Test
    fun testEachAccountHasItsOwnPullList() = runTest {
        // Given
        store.apply(owner, listOf(PullListChangeDto.AddEntry(dc), PullListChangeDto.Mark(mark("2024-10-02", 7), true)), keepAll)

        // When
        store.apply(stranger, listOf(PullListChangeDto.RemoveEntry(dc), PullListChangeDto.Mark(mark("2024-10-02", 7), false)), keepAll)

        // Then
        assertEquals(PullListResponse(listOf(dc), listOf(mark("2024-10-02", 7))), store.load(owner))
        assertEquals(PullListResponse(), store.load(stranger))
    }

    @Test
    fun testAFailedBatchChangesNothing() = runTest {
        // Given
        store.apply(owner, listOf(PullListChangeDto.AddEntry(dc)), keepAll)

        // When: the second change has a week the database can't read
        assertFailsWith<Exception> {
            store.apply(owner, listOf(PullListChangeDto.AddEntry(marvel), PullListChangeDto.Mark(mark("not a date", 1), true)), keepAll)
        }

        // Then
        assertEquals(listOf<PullListEntryDto>(dc), store.load(owner).entries)
    }
}
