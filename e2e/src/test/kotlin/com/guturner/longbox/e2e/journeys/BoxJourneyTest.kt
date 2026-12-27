package com.guturner.longbox.e2e.journeys

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.sorting.entities.ComicBookDividerDraft
import com.guturner.longbox.e2e.Longbox
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Inside a box (FEAT-47): dividers picked up and dropped, the strip of comic tops, and scans that went wrong. */
@OptIn(ExperimentalTestApi::class)
class BoxJourneyTest {
    private val box = "1.1 - Court of Owls"

    private fun Seeded.boxOnTheServer() = runBlocking {
        phone.containerRepository.refreshContainers()
        phone.containerRepository.observeContainers().first().single { it.name == box }
    }

    /** Three comics in the box, with a divider in front of them. */
    private fun Longbox.seedBoxWithDivider(): Seeded {
        val account = seed(boxed = mapOf("Absolute Batman #1" to box, "Absolute Batman #2" to box, "Batman #1" to box))
        runBlocking {
            assertIs<Result.Success<*>>(
                account.phone.containerRepository.addDivider(account.boxes.getValue(box).id, ComicBookDividerDraft("Owls"), position = 0),
            )
        }
        return account
    }

    private fun androidx.compose.ui.test.ComposeUiTest.openTheBox() {
        signIn()
        click(box, substring = true)
        waitForText("1 of 4")
    }

    /** Flips the box on one comic with the mouse wheel. */
    private fun androidx.compose.ui.test.ComposeUiTest.flip() {
        onAllNodes(hasText(" of ", substring = true))[0].performMouseInput { scroll(1f) }
        waitForIdle()
    }

    @Test
    fun testADividerIsPickedUpAndDroppedAtTheEndOfTheBox() = Longbox.serve {
        val account = seedBoxWithDivider()
        app {
            // Given: the box, at its divider
            openTheBox()
            waitForDescription("Divider: Owls")

            // When: the divider is long-pressed, carried to the end, and dropped
            onAllNodes(hasContentDescription("Divider: Owls"))[0].performTouchInput { longClick() }
            waitForText("Drop here", substring = true)
            // The big buttons step aside, as they'd cover Drop here
            waitForNoDescription("Manual UPC Lookup")
            repeat(3) { flip() }
            waitForText("End of box")
            click("Drop here", substring = true)

            // Then: kept behind the last comic, for the account
            eventuallyNow<Any> { account.boxOnTheServer().dividers.single().takeIf { it.position == 3 } }
        }
    }

    @Test
    fun testCarryingADividerCanBeCalledOff() = Longbox.serve {
        val account = seedBoxWithDivider()
        app {
            // Given
            openTheBox()

            // When
            onAllNodes(hasContentDescription("Divider: Owls"))[0].performTouchInput { longClick() }
            click("Cancel")

            // Then: where it was, and the big buttons are back
            waitForNoText("Drop here", substring = true)
            waitForDescription("Manual UPC Lookup")
            assertEquals(0, account.boxOnTheServer().dividers.single().position)
        }
    }

    @Test
    fun testADividersTopInTheStripIsDraggedAlongTheBox() = Longbox.serve {
        seedBoxWithDivider()
        app {
            // Given
            openTheBox()
            val strip = onAllNodes(hasText("1 of 4"))[0]

            // When: a top in the strip is held, then dragged right to run through the box, and let go
            strip.performTouchInput {
                val top = Offset(center.x - 30f, bottom + 18f)
                down(top)
                advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
                moveTo(top + Offset(600f, 0f))
                advanceEventTime(400)
                moveTo(top + Offset(20f, 0f))
                advanceEventTime(100)
                moveTo(top + Offset(-40f, 0f))
                up()
            }

            // Then: still a box of four, wherever it landed
            waitForText(" of 4", substring = true)
        }
    }

    @Test
    fun testComicsArePickedInsideTheBox() = Longbox.serve {
        seedBoxWithDivider()
        app {
            // Given
            openTheBox()
            flip()
            waitForText("2 of 4")

            // When: the comic showing is long-pressed to pick it, then tapped to put it back
            onAllNodes(hasText("2 of 4"))[0].performTouchInput { longClick(Offset(center.x, top - 900f)) }
            waitForText("1 selected")
            onAllNodes(hasText("2 of 4"))[0].performTouchInput { click(Offset(center.x, top - 900f)) }

            // Then
            waitForNoText("1 selected")
        }
    }

    @Test
    fun testAScanMetronDoesNotKnowCanBeLookedAtAndRemovedInsideTheBox() = Longbox.serve {
        // Given: a scan into the box that Metron has no issue for
        val account = seed(scans = emptyMap(), boxed = emptyMap())
        runBlocking {
            account.phone.queueComicBookScan("071486024989", "00211", account.boxes.getValue(box).id)
        }
        eventuallyNow<Any> {
            runBlocking {
                account.phone.collectionRepository.refreshComicBookCollection()
                account.phone.collectionRepository.observeComicBookCollectionEntries().first()
            }
                .takeIf { entries -> entries.size == 1 && entries.none { it.isQueuedOnDevice || (it.comicBook == null && it.state.name == "PENDING") } }
        }
        app {
            signIn()
            click(box, substring = true)

            // When: its cover is opened, to see what went wrong
            click("Not in catalog")

            // Then: the barcode, and what can be done about it
            waitForText("Not found in catalog")
            waitForText("Link to a Metron issue…")
            click("Close")

            // When: it's removed from that same page
            click("Not in catalog")
            clickTopmost("Remove")

            // Then
            eventuallyNow<Any> {
                runBlocking {
                    account.phone.collectionRepository.refreshComicBookCollection()
                    account.phone.collectionRepository.observeComicBookCollectionEntries().first()
                }
                    .takeIf { it.isEmpty() }
            }
        }
    }

    @Test
    fun testScanningABoxsLabelOpensThatBox() = Longbox.serve {
        // Given: the QR code stuck on the box, scanned with the phone's own camera
        val account = seed()
        app(scannedLabel = account.boxes.getValue("1.1 - Court of Owls").id) {
            // When: signed in, which has to come first
            click("Sign in with Google")

            // Then: straight to what's in it
            waitForText("1 of 1")
            onNodeWithText("1.1 - Court of Owls").assertExists()
        }
    }
}
