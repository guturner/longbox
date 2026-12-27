package com.guturner.longbox.server.pulling.ports

import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.pulling.constants.PullListMarkKind
import com.guturner.longbox.domain.pulling.entities.PullList
import com.guturner.longbox.domain.pulling.entities.PullListChange
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.PullListMark
import com.guturner.longbox.domain.pulling.entities.SeriesExclusion
import com.guturner.longbox.domain.pulling.entities.key
import com.guturner.longbox.server.Stores
import com.guturner.longbox.server.pulling.ports.PullListStore
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** What a [PullListStore] does, whether it is Postgres or the fake the service and route tests use. */
abstract class PullListStoreContract<S : Stores>(private val newStores: () -> S) {

    protected lateinit var stores: S
    private val store: PullListStore get() = stores.pullLists
    private val owner: UUID get() = stores.owner
    private val stranger: UUID get() = stores.stranger

    @BeforeTest
    fun setUp() {
        stores = newStores()
    }

    private val keepAll = LocalDate.of(2000, 1, 1)

    private val dc = PullListEntry.ByPublisher("DC Comics")

    private val saga = PullListEntry.BySeries(ComicBookSeriesId(500), "Saga (2012)", "Image", fromIssue = "55")

    private val marvel = PullListEntry.ByPublisher("Marvel")

    private fun mark(
        weekStart: String,
        comicBookId: Long,
        kind: PullListMarkKind = PullListMarkKind.PICKED_UP,
    ) = PullListMark(CalendarDate.parse(weekStart)!!, ComicBookId(comicBookId), kind)

    @Test
    fun testANewAccountHasAnEmptyPullList() = runTest {
        // Then
        assertEquals(PullList(), store.load(owner))
    }

    @Test
    fun testEntriesKeepTheOrderTheyWereAdded() = runTest {
        // When
        store.apply(owner, listOf(PullListChange.AddEntry(saga), PullListChange.AddEntry(marvel), PullListChange.AddEntry(dc)), keepAll)

        // Then
        assertEquals(listOf(saga, marvel, dc), store.load(owner).entries)
    }

    @Test
    fun testAddingAnEntryWithTheSameKeyReplacesItInPlace() = runTest {
        // Given
        store.apply(owner, listOf(PullListChange.AddEntry(dc), PullListChange.AddEntry(marvel)), keepAll)
        val dcWithoutBatman = dc.copy(excludedSeries = listOf(SeriesExclusion(ComicBookSeriesId(10), "Batman (2016)")))

        // When
        val result = store.apply(owner, listOf(PullListChange.AddEntry(dcWithoutBatman)), keepAll)

        // Then
        assertEquals(listOf<PullListEntry>(dcWithoutBatman, marvel), result.entries)
    }

    @Test
    fun testRemovingAnEntryMatchesByKey() = runTest {
        // Given
        store.apply(owner, listOf(PullListChange.AddEntry(saga), PullListChange.AddEntry(dc)), keepAll)

        // When: the device's copy of the series has a stale name; the key is the same
        val result = store.apply(owner, listOf(PullListChange.RemoveEntry(saga.copy(seriesName = "Saga"))), keepAll)

        // Then
        assertEquals(listOf<PullListEntry>(dc), result.entries)
    }

    @Test
    fun testMarksAreSetAndClearedIdempotently() = runTest {
        // Given
        val picked = mark("2024-10-02", 7)
        val skipped = mark("2024-10-02", 8, PullListMarkKind.SKIPPED)

        // When: set twice, cleared once, cleared again
        store.apply(owner, listOf(PullListChange.Mark(picked, true), PullListChange.Mark(picked, true), PullListChange.Mark(skipped, true)), keepAll)
        val result = store.apply(owner, listOf(PullListChange.Mark(picked, false), PullListChange.Mark(picked, false)), keepAll)

        // Then
        assertEquals(listOf(skipped), result.marks)
    }

    @Test
    fun testMarksBeforeTheCutoffAreDropped() = runTest {
        // Given
        store.apply(owner, listOf(PullListChange.Mark(mark("2024-08-07", 1), true), PullListChange.Mark(mark("2024-08-14", 2), true)), keepAll)

        // When
        val result = store.apply(owner, emptyList(), keepMarksFrom = LocalDate.of(2024, 8, 14))

        // Then
        assertEquals(listOf(mark("2024-08-14", 2)), result.marks)
    }

    @Test
    fun testEachAccountHasItsOwnPullList() = runTest {
        // Given
        store.apply(owner, listOf(PullListChange.AddEntry(dc), PullListChange.Mark(mark("2024-10-02", 7), true)), keepAll)

        // When
        store.apply(stranger, listOf(PullListChange.RemoveEntry(dc), PullListChange.Mark(mark("2024-10-02", 7), false)), keepAll)

        // Then
        assertEquals(PullList(listOf(dc), listOf(mark("2024-10-02", 7))), store.load(owner))
        assertEquals(PullList(), store.load(stranger))
    }
}
