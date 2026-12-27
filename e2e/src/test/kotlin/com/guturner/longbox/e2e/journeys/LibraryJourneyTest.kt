package com.guturner.longbox.e2e.journeys

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import com.guturner.longbox.e2e.Longbox
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/** The library and a box flipped through like the real one: dividers, picking several, sorting, filtering. */
@OptIn(ExperimentalTestApi::class)
class LibraryJourneyTest {
    private fun Seeded.library() = runBlocking {
        phone.collectionRepository.refreshComicBookCollection()
        phone.collectionRepository.observeComicBookCollectionEntries().first()
    }

    private fun Seeded.boxes() = runBlocking {
        phone.containerRepository.refreshContainers()
        phone.containerRepository.observeContainers().first()
    }

    /** Every comic in one box, so there's a box to flip through. */
    private fun Longbox.seedOneFullBox() = seed(
        boxed = mapOf("Absolute Batman #1" to "1.1 - Court of Owls", "Absolute Batman #2" to "1.1 - Court of Owls", "Batman #1" to "1.1 - Court of Owls"),
    )

    @Test
    fun testABoxIsFlippedThroughAndGetsADivider() = Longbox.serve {
        val account = seedOneFullBox()
        app {
            // Given: the box, opened
            signIn()
            click("1.1 - Court of Owls", substring = true)
            waitForText("1 of 3")

            // When: flipped on with the mouse wheel, as on the desktop
            onAllNodes(hasText("of 3", substring = true))[0].performMouseInput { scroll(1f) }
            waitForText("2 of 3")

            // When: a divider is put in front of the comic showing
            clickDescribed("Add divider")
            typeInDialog("Owls")
            click("Add")

            // Then: kept in the box for the account
            val divider = eventuallyNow { account.boxes().single { it.name == "1.1 - Court of Owls" }.dividers.singleOrNull() }
            assertEquals("Owls", divider.title)

            // When: the divider is opened and taken out again
            waitForDescription("Divider: Owls").performClick()
            click("Remove")

            // Then
            eventuallyNow<Any> { account.boxes().single { it.name == "1.1 - Court of Owls" }.takeIf { it.dividers.isEmpty() } }
        }
    }

    @Test
    fun testAComicIsMovedOutOfItsBoxByLongPressingIt() = Longbox.serve {
        val account = seedOneFullBox()
        app {
            // Given
            signIn()
            click("1.1 - Court of Owls", substring = true)
            waitForText("1 of 3")

            // When: the comic showing is long-pressed, and moved to the long box
            onAllNodes(hasText("of 3", substring = true))[0].performTouchInput { longClick(center.copy(y = center.y - 600f)) }
            waitForText("1 selected")
            click("Move 1")
            click("Long Box 1", substring = true)

            // Then
            eventuallyNow<Any> { account.library().takeIf { library -> library.count { it.containerId == account.boxes.getValue("Long Box 1").id } == 1 } }
        }
    }

    @Test
    fun testSeveralComicsArePickedAndMovedTogether() = Longbox.serve {
        val account = seed(boxed = emptyMap())
        app {
            // Given: every comic, as a grid
            signIn()
            clickDescribed("Menu")
            click("Show All Comics")
            waitForText("Longbox · 3")

            // When: two are picked by long-pressing, then moved to a box together
            onAllNodes(hasText("Absolute Batman (2024)"))[0].performTouchInput { longClick() }
            onAllNodes(hasText("Absolute Batman (2024)"))[1].performClick()
            click("Move 2")
            click("Long Box 1", substring = true)

            // Then
            eventuallyNow<Any> { account.library().takeIf { library -> library.count { it.containerId == account.boxes.getValue("Long Box 1").id } == 2 } }
        }
    }

    @Test
    fun testTheLibraryIsSortedAndFiltered() = Longbox.serve {
        seed(boxed = emptyMap())
        app {
            // Given
            signIn()
            clickDescribed("Menu")
            click("Show All Comics")
            waitForText("Longbox · 3")

            // When: sorted, with a second level
            clickDescribed("Sort")
            waitForText("Sort entries")
            click("+ Add level")
            click("Apply")

            // When: filtered to one series, then cleared
            clickDescribed("Filter")
            click("Title")
            clickTopmost("Batman (2024)")
            click("Done")

            // Then: only that series shows, until the filters are cleared
            waitForNoText("Absolute Batman (2024)")
            clickDescribed("Filter")
            click("Clear all")
            waitForText("Absolute Batman (2024)")
        }
    }

    @Test
    fun testScansMetronDoesNotKnowAreRemovedTogether() = Longbox.serve {
        // Given: a barcode Metron has no issue for
        val account = seed(scans = mapOf("Unknown #1" to "07148602498900211"), boxed = emptyMap(), boxes = emptyMap())
        app {
            signIn()
            clickDescribed("Menu")
            click("Show All Comics")

            // When: the failed scans are cleared from the menu
            clickDescribed("Menu")
            click("Remove all unresolved")
            onAllNodes(hasText("Remove")).fetchSemanticsNodes().takeIf { it.isNotEmpty() }?.let { click("Remove") }

            // Then
            eventuallyNow<Any> { account.library().takeIf { it.isEmpty() } }
        }
    }

    @Test
    fun testAScanMetronDoesNotKnowIsLinkedByHand() = Longbox.serve {
        // Given: Absolute Batman #2 with a barcode Metron doesn't have
        val account = seed(scans = mapOf("Unknown #2" to "07148602498900211"), boxed = emptyMap(), boxes = emptyMap())
        app {
            signIn()
            clickDescribed("Menu")
            click("Show All Comics")

            // When
            click("Unknown")
            click("Link to a Metron issue…")
            typeInDialog("Absolute")
            click("Absolute Batman (2024)")
            click("Absolute Batman (2024) #2")

            // Then: it's that comic for every device, and keeps the barcode it was scanned with
            val linked = eventuallyNow { account.library().singleOrNull { it.isLinkedByHand } }
            assertEquals("Absolute Batman (2024) #2", linked.comicBook?.displayTitle)
            assertEquals("07148602498900211", linked.scannedBarcode)
            waitForText("Absolute Batman (2024)")
        }
    }
}
