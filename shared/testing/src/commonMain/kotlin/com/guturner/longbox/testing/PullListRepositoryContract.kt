package com.guturner.longbox.testing

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.collecting.entities.ComicBookIssueNumber
import com.guturner.longbox.domain.collecting.entities.ComicBookSeries
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.SeriesExclusion
import com.guturner.longbox.domain.pulling.repositories.PullListRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * What a [PullListRepository] does, whether it's the fake the view model and screen tests use or the real one against
 * the real server (`PullListAgainstServerTest` in `:e2e`).
 */
abstract class PullListRepositoryContract {

    /** An account with nothing on its pull list, seen from one of its devices. */
    interface Account {
        val pullList: PullListRepository

        /** The pull list as another of the account's devices finds it. A fake is the account, so it's its own other device. */
        suspend fun onAnotherDevice(): PullListRepository = pullList
    }

    /** Runs [test] on a fresh account. */
    protected abstract fun onAnAccount(test: suspend Account.() -> Unit): TestResult

    private suspend fun Account.elsewhere(): PullListRepository = onAnotherDevice().also { assertIs<Result.Success<Unit>>(it.refreshPullList()) }

    private suspend fun PullListRepository.shown(): List<PullListEntry> = observePullList().first()

    private val dc = PullListEntry.ByPublisher("DC Comics")
    private val saga = PullListEntry.BySeries(ComicBookSeriesId(20), "Saga", "Image Comics", fromIssue = "1")

    @Test
    fun testEntriesAreListedInTheOrderTheyWereAdded() = onAnAccount {
        // When
        pullList.addToPullList(saga)
        pullList.addToPullList(dc)

        // Then
        assertEquals(listOf(saga, dc), pullList.shown())
        assertEquals(listOf(saga, dc), elsewhere().shown())
    }

    @Test
    fun testAnEntryAddedAgainReplacesTheOneThereInItsPlace() = onAnAccount {
        // Given
        pullList.addToPullList(dc)
        pullList.addToPullList(saga)
        val dcWithoutBatman = dc.copy(excludedSeries = listOf(SeriesExclusion(ComicBookSeriesId(10), "Batman")))

        // When: DC again, less a title, then other issues of the same series
        pullList.addToPullList(dcWithoutBatman)
        pullList.addToPullList(saga.copy(fromIssue = "60"))

        // Then
        val expected = listOf(dcWithoutBatman, saga, saga.copy(fromIssue = "60"))
        assertEquals(expected, pullList.shown())
        assertEquals(expected, elsewhere().shown())
    }

    @Test
    fun testAnEntryIsRemovedWhateverItExcludes() = onAnAccount {
        // Given
        pullList.addToPullList(dc.copy(excludedSeries = listOf(SeriesExclusion(ComicBookSeriesId(10), "Batman"))))
        pullList.addToPullList(saga)

        // When: by one that names the same publisher, and again
        repeat(2) { pullList.removeFromPullList(dc) }

        // Then
        assertEquals(listOf<PullListEntry>(saga), pullList.shown())
        assertEquals(listOf<PullListEntry>(saga), elsewhere().shown())
    }

    @Test
    fun testAComicIsOnThePullListWhenAnEntryCoversIt() = onAnAccount {
        // Given
        pullList.addToPullList(dc.copy(excludedSeries = listOf(SeriesExclusion(ComicBookSeriesId(10), "Batman"))))

        // Then
        assertTrue(pullList.isComicBookOnPullList(comicIn(ComicBookSeriesId(11))))
        assertFalse(pullList.isComicBookOnPullList(comicIn(ComicBookSeriesId(10))))
    }

    @Test
    fun testPickUpsAndSkipsAreKeptPerWeekAndApart() = onAnAccount {
        // When: one comic is picked up and another skipped this week, and a third skipped the week after
        pullList.togglePickedUp(WEEK, ComicBookId(1))
        pullList.toggleSkipped(WEEK, ComicBookId(2))
        pullList.toggleSkipped(WEEK_AFTER, ComicBookId(3))

        // Then
        for (device in listOf(pullList, elsewhere())) {
            assertEquals(setOf(ComicBookId(1)), device.observeThisWeekPickUps(WEEK).first())
            assertEquals(setOf(ComicBookId(2)), device.observeThisWeekSkips(WEEK).first())
            assertEquals(emptySet(), device.observeThisWeekPickUps(WEEK_AFTER).first())
            assertEquals(setOf(ComicBookId(3)), device.observeThisWeekSkips(WEEK_AFTER).first())
        }

        // When: both of this week's are taken back
        pullList.togglePickedUp(WEEK, ComicBookId(1))
        pullList.toggleSkipped(WEEK, ComicBookId(2))

        // Then
        assertEquals(emptySet(), pullList.observeThisWeekPickUps(WEEK).first())
        assertEquals(emptySet(), elsewhere().observeThisWeekSkips(WEEK).first())
        assertEquals(setOf(ComicBookId(3)), pullList.observeThisWeekSkips(WEEK_AFTER).first())
    }

    private fun comicIn(series: ComicBookSeriesId) = ComicBook(
        id = ComicBookId(1),
        publisher = ComicBookPublisher(PublisherId(2), "DC Comics"),
        series = ComicBookSeries(series, "A series", "Series", 1, 2026),
        issueNumber = ComicBookIssueNumber("1"),
        title = null,
        coverDate = null,
        storeDate = null,
        summary = null,
        coverA = ComicBookCover("Cover A", null, null),
        variantCovers = emptyList(),
        credits = emptyList(),
        storyArcs = emptyList(),
        upc = null,
    )

    private companion object {
        /** Far enough ahead that the server, which forgets old weeks, keeps them whenever this runs. */
        val WEEK = CalendarDate(2099, 1, 7)
        val WEEK_AFTER = CalendarDate(2099, 1, 14)
    }
}
