package com.guturner.longbox.e2e.journeys

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.e2e.Longbox
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.Test

/** This week's pull list, worked through: issues skipped and taken back, series let go of and kept, on a phone too. */
@OptIn(ExperimentalTestApi::class)
class PullListEditingJourneyTest {
    /** The account pulls everything DC puts out. */
    private fun Longbox.seedPullingDc() = seed(boxed = emptyMap()).also {
        runBlocking { it.phone.pullList.addToPullList(PullListEntry.ByPublisher("DC Comics")) }
    }

    private fun Seeded.exclusions() = runBlocking {
        phone.pullList.refreshPullList()
        phone.pullList.observePullList().first().filterIsInstance<PullListEntry.ByPublisher>().flatMap { it.excludedSeries }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.openPullList() {
        signIn()
        clickDescribed("Menu")
        click("Pull List")
        waitForText("Absolute Batman")
    }

    @Test
    fun testASeriesLetGoFromItsMenuIsKeptWithUndo() = Longbox.serve {
        val account = seedPullingDc()
        app {
            // Given
            openPullList()

            // When: the series is let go of from the issue's menu
            onAllNodes(hasText("Absolute Batman"))[0].performTouchInput { longClick() }
            click("Exclude series", substring = true)

            // Then: said so, with a way back
            waitForText("No longer pulling", substring = true)
            eventuallyNow<Any> { account.exclusions().takeIf { it.isNotEmpty() } }

            // When: undone
            clickTopmost("Undo")

            // Then
            eventuallyNow<Any> { account.exclusions().takeIf { it.isEmpty() } }
        }
    }

    @Test
    fun testASkippedIssueIsTakenBackFromTheNoticeOrTheRow() = Longbox.serve {
        seedPullingDc()
        app {
            // Given
            openPullList()

            // When: skipped, then taken back from the notice
            onAllNodes(hasText("Skip"))[0].revealed().performClick()
            waitForText("Skipped", substring = true)
            clickTopmost("Undo")

            // Then: Skip is offered again
            waitForNoText("Skipped", substring = true)

            // When: skipped from the issue's menu, then taken back on the row itself
            onAllNodes(hasText("Absolute Batman"))[0].performTouchInput { longClick() }
            click("Exclude this issue")
            waitForText("Skipped", substring = true)
            onAllNodes(hasText("Undo"))[0].performClick()

            // Then
            waitForNoText("Skipped", substring = true)
        }
    }

    @Test
    fun testOnAPhoneTheListIsOneColumnUnderATwoLineTitleAndLeadsToScanning() = Longbox.serve {
        seedPullingDc()
        app(TestPlatform(googleToken(Longbox.OWNER), scanner = FakeCamera(), isCompactLayout = true)) {
            // Given
            signIn()
            clickDescribed("Menu")
            click("Pull List")

            // Then: the week under the title
            waitForText("Dec 23", substring = true)
            waitForText("Absolute Batman")

            // When
            clickDescribed("Scan")

            // Then: the week's comics, to check off as they're scanned
            waitForDescription("not scanned", substring = true)
        }
    }
}
