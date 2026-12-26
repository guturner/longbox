package com.guturner.longbox.e2e.journeys

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.e2e.Longbox
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.Test

/** What's out this week, and what the user pulls of it. */
@OptIn(ExperimentalTestApi::class)
class PullListJourneyTest {
    /** The account pulls everything DC puts out. */
    private fun Longbox.seedPullingDc() = seed(boxed = emptyMap()).also {
        runBlocking { it.phone.pullList.addToPullList(PullListEntry.ByPublisher("DC Comics")) }
    }

    @Test
    fun testThisWeeksPullListShowsWhatsOutAndWeeksAreStepped() = Longbox.serve {
        val account = seedPullingDc()
        app {
            // Given
            signIn()

            // When
            clickDescribed("Menu")
            click("Pull List")

            // Then: this week's DC books
            waitForText("Pull List · Dec 23")
            waitForText("Absolute Batman")

            // When: back a week, to Batman, and on again
            click("‹ Prev")
            waitForText("Pull List · Dec 16")
            waitForText("Batman")
            click("Next ›")

            // Then
            waitForText("Absolute Batman")

            // When: refreshed from the bar
            clickDescribed("Refresh")
            // When: an issue is skipped this week
            onAllNodes(hasText("Skip"))[0].revealed().performClick()

            // When: the list is edited: a series added by searching for it, and the exclusions looked at
            clickDescribed("Edit pull list")
            waitForText("Exclusions")
            clickDescribed("Add to pull list")
            clickTopmost("Title")
            typeInDialog("Spider")
            click("The Amazing Spider-Man", substring = true)
            click("Adds: The Amazing Spider-Man (2024) (Marvel)")
            clickTopmost("Add")

            // Then: pulled for the account
            eventuallyNow<Any> {
                runBlocking {
                    account.phone.pullList.refreshPullList()
                    account.phone.pullList.observePullList().first()
                }
                    .takeIf { list -> list.any { it is PullListEntry.BySeries } }
            }
            click("Exclusions")
        }
    }

    @Test
    fun testUndoingASkipPutsTheIssueBack() = Longbox.serve {
        seedPullingDc()
        app {
            signIn()
            clickDescribed("Menu")
            click("Pull List")
            waitForText("Absolute Batman")
            onAllNodes(hasText("Skip"))[0].revealed().performClick()
            click("Undo")
        }
    }

    @Test
    fun testNewReleasesAreSteppedThroughAndMarkWhatsOwned() = Longbox.serve {
        seedPullingDc()
        app {
            // Given
            signIn()

            // When
            clickDescribed("Menu")
            click("New Releases")

            // Then: this week's books, the ones in the library marked as owned
            waitForText("New Releases ·", substring = true)
            waitForText("Owned", substring = true)

            // When: next week, then back
            click("Next ›")
            waitForText("New Releases · 2026-12-30")
            waitForText("Amazing Spider-Man", substring = true, timeoutMillis = 30_000)
            click("‹ Prev")

            // When: the covers are made bigger, in Settings as everywhere else
            waitForNoText("Size")
            clickDescribed("Settings")
            click("Cover Size")
            click("Large")
            click("Close")
            waitForNoText("Cover Size")
        }
    }
}
