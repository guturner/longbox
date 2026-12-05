package com.guturner.longbox.data.pulling.repositories

import com.guturner.longbox.data.Fixtures.makeBatmanComicBook
import com.guturner.longbox.data.Fixtures.makeDcComicBook
import com.guturner.longbox.data.common.stores.InMemoryKeyValueStore
import com.guturner.longbox.domain.collecting.entities.CalendarDate
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.SeriesExclusion
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KeyValueStorePullListRepositoryTest {

    private val scope = TestScope(UnconfinedTestDispatcher())

    private fun repo(
        store: InMemoryKeyValueStore = InMemoryKeyValueStore(),
        nowMillis: () -> Long = { 0L },
    ) = KeyValueStorePullListRepository(store, scope, nowMillis)

    private val dcEntry = PullListEntry.ByPublisher("DC Comics")
    private val batmanEntry = PullListEntry.BySeries(ComicBookSeriesId(10), "Batman (2016)", "DC Comics")

    @Test
    fun testStartsEmpty() = runTest {
        // Given
        val entries = repo().observePullList().first()

        // Then
        assertTrue(entries.isEmpty())
    }

    @Test
    fun testAddPublisherAppearsInObservable() = runTest {
        // Given
        val r = repo()

        // When
        r.addToPullList(dcEntry)

        // Then
        val entries = r.observePullList().first()
        assertEquals(listOf(dcEntry), entries)
    }

    @Test
    fun testAddSeriesAppearsInObservable() = runTest {
        // Given
        val r = repo()

        // When
        r.addToPullList(batmanEntry)

        // Then
        val entries = r.observePullList().first()
        assertEquals(listOf(batmanEntry), entries)
    }

    @Test
    fun testRemovedEntryDisappearsFromObservable() = runTest {
        // Given
        val r = repo()

        // When
        r.addToPullList(dcEntry)
        r.addToPullList(batmanEntry)
        r.removeFromPullList(dcEntry)

        // Then
        val entries = r.observePullList().first()
        assertEquals(listOf(batmanEntry), entries)
        assertFalse(dcEntry in entries)
    }

    @Test
    fun testDuplicateAddIsIdempotent() = runTest {
        // Given
        val r = repo()

        // When
        r.addToPullList(dcEntry)
        r.addToPullList(dcEntry)

        // Then
        assertEquals(1, r.observePullList().first().size)
    }

    @Test
    fun testPersistedAcrossRestart() = runTest {
        // Given
        val store = InMemoryKeyValueStore()
        val r1 = repo(store)

        // When
        r1.addToPullList(dcEntry)
        r1.addToPullList(batmanEntry)

        // Simulate app restart with same store
        val r2 = repo(store)

        // Then
        val entries = r2.observePullList().first()
        assertEquals(2, entries.size)
        assertTrue(dcEntry in entries)
        assertTrue(batmanEntry in entries)
    }

    @Test
    fun testRangesAndExclusionsPersistAcrossRestart() = runTest {
        // Given
        val store = InMemoryKeyValueStore()
        val dcWithoutBatman = PullListEntry.ByPublisher("DC Comics", listOf(SeriesExclusion(ComicBookSeriesId(10), "Batman (2016)")))
        val batmanRun = PullListEntry.BySeries(ComicBookSeriesId(10), "Batman (2016)", "DC Comics", fromIssue = "125", toIssue = "150")
        val batmanOnward = PullListEntry.BySeries(ComicBookSeriesId(10), "Batman (2016)", "DC Comics", fromIssue = "151")
        val r1 = repo(store)

        // When
        listOf(dcWithoutBatman, batmanRun, batmanOnward).forEach { r1.addToPullList(it) }
        val r2 = repo(store)

        // Then
        assertEquals(listOf(dcWithoutBatman, batmanRun, batmanOnward), r2.observePullList().first())
    }

    @Test
    fun testListsSavedBeforeRangesAndExclusionsStillLoad() = runTest {
        // Given: the JSON an earlier version wrote, without the newer fields
        val store = InMemoryKeyValueStore()
        store.write(
            "pull-list-v1",
            """{"entries":[{"type":"publisher","name":"DC Comics"},{"type":"series","id":10,"name":"Batman (2016)","publisherName":"DC Comics"}]}""",
        )

        // When
        val entries = repo(store).observePullList().first()

        // Then: whole publisher, whole series, as before
        assertEquals(listOf(dcEntry, batmanEntry), entries)
    }

    @Test
    fun testEntriesWithoutRangesOrExclusionsAreSavedInTheOriginalShape() = runTest {
        // Given
        val store = InMemoryKeyValueStore()
        val r = repo(store)

        // When
        r.addToPullList(dcEntry)
        r.addToPullList(batmanEntry)

        // Then: nothing an older version would trip over
        assertEquals(
            """{"entries":[{"type":"publisher","name":"DC Comics"},{"type":"series","id":10,"name":"Batman (2016)","publisherName":"DC Comics"}]}""",
            store.read("pull-list-v1"),
        )
    }

    @Test
    fun testIsOnPullListMatchesPublisher() = runTest {
        // Given
        val r = repo()

        // When
        r.addToPullList(dcEntry)

        // Then
        val comic = makeDcComicBook()
        assertTrue(r.isComicBookOnPullList(comic))
    }

    @Test
    fun testIsOnPullListFalseForNonFollowedPublisher() = runTest {
        // Given
        val r = repo()

        // When
        r.addToPullList(PullListEntry.ByPublisher("Marvel"))

        // Then
        val comic = makeDcComicBook()
        assertFalse(r.isComicBookOnPullList(comic))
    }

    @Test
    fun testIsOnPullListMatchesSeries() = runTest {
        // Given
        val r = repo()

        // When
        r.addToPullList(batmanEntry)

        // Then
        val comic = makeBatmanComicBook()
        assertTrue(r.isComicBookOnPullList(comic))
    }

    private val week1 = CalendarDate(2026, 11, 23) // Monday
    private val week2 = CalendarDate(2026, 11, 30) // Following Monday
    private val comic1 = ComicBookId(101)
    private val comic2 = ComicBookId(202)

    @Test
    fun testWeekChecksStartEmpty() = runTest {
        // When
        val checked = repo().observeThisWeekPickUps(week1).first()

        // Then
        assertTrue(checked.isEmpty())
    }

    @Test
    fun testToggleCheckAddsComicId() = runTest {
        // Given
        val r = repo()

        // When
        r.togglePickedUp(week1, comic1)

        // Then
        val checked = r.observeThisWeekPickUps(week1).first()
        assertTrue(comic1 in checked)
    }

    @Test
    fun testToggleCheckRemovesIfAlreadyChecked() = runTest {
        // Given
        val r = repo()

        // When
        r.togglePickedUp(week1, comic1)
        r.togglePickedUp(week1, comic1)

        // Then
        val checked = r.observeThisWeekPickUps(week1).first()
        assertFalse(comic1 in checked)
    }

    @Test
    fun testChecksAreWeekScoped() = runTest {
        // Given
        val r = repo()

        // When
        r.togglePickedUp(week1, comic1)

        // Then
        val week2Checks = r.observeThisWeekPickUps(week2).first()
        assertTrue(week2Checks.isEmpty())
    }

    @Test
    fun testMultipleComicsInSameWeek() = runTest {
        // Given
        val r = repo()

        // When
        r.togglePickedUp(week1, comic1)
        r.togglePickedUp(week1, comic2)

        // Then
        val checked = r.observeThisWeekPickUps(week1).first()
        assertEquals(setOf(comic1, comic2), checked)
    }

    @Test
    fun testWeekChecksPersistAcrossRestart() = runTest {
        val store = InMemoryKeyValueStore()
        val r1 = repo(store)
        r1.togglePickedUp(week1, comic1)
        r1.togglePickedUp(week1, comic2)

        val r2 = repo(store)
        val checked = r2.observeThisWeekPickUps(week1).first()
        assertEquals(setOf(comic1, comic2), checked)
    }

    // — week skip tests —

    @Test
    fun testWeekSkipsStartEmpty() = runTest {
        val skipped = repo().observeThisWeekSkips(week1).first()
        assertTrue(skipped.isEmpty())
    }

    @Test
    fun testToggleSkipAddsComicId() = runTest {
        val r = repo()
        r.toggleSkipped(week1, comic1)
        val skipped = r.observeThisWeekSkips(week1).first()
        assertTrue(comic1 in skipped)
    }

    @Test
    fun testToggleSkipRemovesIfAlreadySkipped() = runTest {
        val r = repo()
        r.toggleSkipped(week1, comic1)
        r.toggleSkipped(week1, comic1)
        val skipped = r.observeThisWeekSkips(week1).first()
        assertFalse(comic1 in skipped)
    }

    @Test
    fun testSkipsAreWeekScoped() = runTest {
        val r = repo()
        r.toggleSkipped(week1, comic1)
        val week2Skips = r.observeThisWeekSkips(week2).first()
        assertTrue(week2Skips.isEmpty())
    }

    @Test
    fun testSkipsAndChecksAreIndependent() = runTest {
        val r = repo()
        r.togglePickedUp(week1, comic1)
        r.toggleSkipped(week1, comic2)
        assertTrue(comic1 in r.observeThisWeekPickUps(week1).first())
        assertFalse(comic2 in r.observeThisWeekPickUps(week1).first())
        assertFalse(comic1 in r.observeThisWeekSkips(week1).first())
        assertTrue(comic2 in r.observeThisWeekSkips(week1).first())
    }

    @Test
    fun testWeekSkipsPersistAcrossRestart() = runTest {
        val store = InMemoryKeyValueStore()
        val r1 = repo(store)
        r1.toggleSkipped(week1, comic1)
        r1.toggleSkipped(week1, comic2)

        val r2 = repo(store)
        val skipped = r2.observeThisWeekSkips(week1).first()
        assertEquals(setOf(comic1, comic2), skipped)
    }

    // — prune tests —

    // "today" = 2026-11-28; cutoff = 56 days prior = 2026-10-03
    // epoch day for 2026-11-28 = CalendarDate(2026,11,28).epochDay
    private val nowEpochMillis: Long = CalendarDate(2026, 11, 28).epochDay * 86_400_000L

    // older than 8 weeks before today → should be pruned
    private val oldWeek = CalendarDate(2026, 9, 1) // 2026-09-01, well before 2026-10-03

    @Test
    fun testOldChecksArePrunedOnLoad() = runTest {
        val store = InMemoryKeyValueStore()
        // Populate old + recent checks via a "timeless" repo (nowMillis=0 → no pruning)
        val r1 = repo(store, nowMillis = { 0L })
        r1.togglePickedUp(oldWeek, comic1)
        r1.togglePickedUp(week1, comic2) // week1 = 2026-11-23, recent

        // Reload with real clock — old week should be pruned
        val r2 = repo(store, nowMillis = { nowEpochMillis })
        val oldChecked = r2.observeThisWeekPickUps(oldWeek).first()
        val recentChecked = r2.observeThisWeekPickUps(week1).first()
        assertTrue(oldChecked.isEmpty(), "Old week checks should be pruned")
        assertEquals(setOf(comic2), recentChecked)
    }

    @Test
    fun testOldSkipsArePrunedOnLoad() = runTest {
        val store = InMemoryKeyValueStore()
        val r1 = repo(store, nowMillis = { 0L })
        r1.toggleSkipped(oldWeek, comic1)
        r1.toggleSkipped(week1, comic2)

        val r2 = repo(store, nowMillis = { nowEpochMillis })
        assertTrue(r2.observeThisWeekSkips(oldWeek).first().isEmpty(), "Old week skips should be pruned")
        assertEquals(setOf(comic2), r2.observeThisWeekSkips(week1).first())
    }

    @Test
    fun testRecentChecksAreRetainedOnLoad() = runTest {
        val store = InMemoryKeyValueStore()
        val r1 = repo(store, nowMillis = { 0L })
        r1.togglePickedUp(week1, comic1)
        r1.togglePickedUp(week2, comic2) // week2 = 2026-11-30, also recent

        val r2 = repo(store, nowMillis = { nowEpochMillis })
        assertEquals(setOf(comic1), r2.observeThisWeekPickUps(week1).first())
        assertEquals(setOf(comic2), r2.observeThisWeekPickUps(week2).first())
    }

    @Test
    fun testPrunedDataIsRePersisted() = runTest {
        val store = InMemoryKeyValueStore()
        val r1 = repo(store, nowMillis = { 0L })
        r1.togglePickedUp(oldWeek, comic1)
        r1.togglePickedUp(week1, comic2)

        // Load with pruning — triggers re-persist of trimmed data
        repo(store, nowMillis = { nowEpochMillis })

        // A third repo load (nowMillis=0 again) should still not see the old week,
        // because the pruned snapshot was written back to the store
        val r3 = repo(store, nowMillis = { 0L })
        assertTrue(r3.observeThisWeekPickUps(oldWeek).first().isEmpty())
        assertEquals(setOf(comic2), r3.observeThisWeekPickUps(week1).first())
    }

    @Test
    fun testNoPruningWhenNowMillisIsZero() = runTest {
        // Default nowMillis={0L} means cutoff is day 0 − 56 = negative → nothing pruned
        val store = InMemoryKeyValueStore()
        val r1 = repo(store, nowMillis = { 0L })
        r1.togglePickedUp(oldWeek, comic1)

        val r2 = repo(store, nowMillis = { 0L })
        // With zero clock, nothing is pruned — data survives
        assertEquals(setOf(comic1), r2.observeThisWeekPickUps(oldWeek).first())
    }
}
