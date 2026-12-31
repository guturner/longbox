package com.guturner.longbox.e2e.journeys

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextInput
import com.guturner.longbox.e2e.Longbox
import com.guturner.longbox.server.FakeMetron
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Scanning on the phone: into a box, a second copy, checking in a shop, and searching the shelf by barcode. */
@OptIn(ExperimentalTestApi::class)
class ScanJourneyTest {
    private fun Seeded.library() = runBlocking {
        phone.collectionRepository.refreshComicBookCollection()
        phone.collectionRepository.observeComicBookCollectionEntries().first()
    }

    private fun Longbox.phone(camera: FakeCamera) = platformOf(Longbox.OWNER, scanner = camera, isCompactLayout = true)

    @Test
    fun testComicsAreScannedIntoABoxAndASecondCopyIsAskedAbout() = Longbox.serve {
        val account = seed(scans = mapOf("Batman #1" to Longbox.BATMAN_UPC + "00111"), boxed = emptyMap())
        val camera = FakeCamera()
        app(phone(camera)) {
            // Given: the long box, opened, and its scanner
            signIn()
            click("Long Box 1", substring = true)
            clickDescribed("Scan")

            // When: a new comic is scanned
            read(camera, Longbox.ABSOLUTE_BATMAN_UPC + "00111")

            // Then: added into the box, counted for this session
            waitForText("1 added this session")
            eventuallyNow<Any> {
                account.library().takeIf { library -> library.any { it.containerId == account.boxes.getValue("Long Box 1").id } }
            }

            // When: a comic already in the library is scanned
            read(camera, Longbox.BATMAN_UPC + "00111")
            waitForText("Already in your library")

            // Then: asked about first, and a second copy added on the say-so, in the box it was scanned into
            click("Add copy")
            val box = account.boxes.getValue("Long Box 1").id
            eventuallyNow<Any> {
                account.library().takeIf { library -> library.sumOf { it.copyCount } == 3 && library.all { it.containerId == box } }
            }
            click("Done")
        }
    }

    @Test
    fun testInAShopTheScannerSaysWhatsAlreadyOwned() = Longbox.serve {
        val account = seed(scans = mapOf("Batman #1" to Longbox.BATMAN_UPC + "00111"), boxed = emptyMap())
        val camera = FakeCamera()
        app(phone(camera)) {
            // Given: the library on the phone, and the scanner, checking rather than adding
            signIn()
            clickDescribed("Menu")
            click("Show All Comics")
            waitForText("Longbox · 1")
            clickDescribed("Scan")
            click("Already In Collection?")

            // When: a comic in the library is scanned, then one that isn't
            read(camera, Longbox.BATMAN_UPC + "00111")
            waitForText("You own this")
            read(camera, Longbox.ABSOLUTE_BATMAN_UPC + "00111")

            // Then: the one not owned can be added once bought
            click("I bought it: add to collection")
            eventuallyNow<Any> { account.library().takeIf { it.size == 2 } }
        }
    }

    @Test
    fun testTheShelfIsSearchedByScanningABarcode() = Longbox.serve {
        seed()
        val camera = FakeCamera()
        app(phone(camera)) {
            // Given
            signIn()

            // When: a comic's barcode is scanned from the shelf
            clickDescribed("Scan to search")
            read(camera, Longbox.BATMAN_UPC + "00111")

            // Then: the box it's in is found
            waitForDescription("matches", substring = true)
        }
    }

    @Test
    fun testWithoutACameraABarcodeIsTypedIn() = Longbox.serve {
        val account = seed(scans = emptyMap(), boxed = emptyMap())
        app {
            // Given: the desktop, inside a box
            signIn()
            click("Long Box 1", substring = true)

            // When: a barcode is typed in, from the big button
            clickDescribed("Manual Lookup")
            val fields = onAllNodes(hasSetTextAction())
            val count = fields.fetchSemanticsNodes().size
            fields[count - 2].revealed().performTextInput(Longbox.BATMAN_UPC)
            fields[count - 1].revealed().performTextInput("00111")
            clickTopmost("Add")

            // Then
            eventuallyNow<Any> { account.library().takeIf { it.isNotEmpty() } }
            assertEquals(1, account.library().size)
        }
    }

    @Test
    fun testAComicFromBeforeBarcodesIsLookedUpByItsTitle() = Longbox.serve {
        // Given: Metron has no barcode for it either (FEAT-55)
        metron.issues += FakeMetron.Issue(77, "", "Conan the Barbarian", "1", storeDate = "1970-10-01", seriesId = 9200, publisher = "Marvel")
        val account = seed(scans = emptyMap(), boxed = emptyMap())
        app {
            signIn()
            click("Long Box 1", substring = true)
            clickDescribed("Manual Lookup")

            // When
            clickTopmost("Title")
            onNode(hasSetTextAction() and hasText("Title")).revealed().performTextInput("conan")
            click("Conan the Barbarian (2024)", substring = true)
            onNode(hasSetTextAction() and hasText("Issue #")).revealed().performTextInput("1")
            clickTopmost("Find")
            waitForText("Tap the issue to add it.")
            clickTopmost("Conan the Barbarian (2024) #1")
            waitForText("Added Conan the Barbarian (2024) #1")

            // Then: the phone has it, in the box it was added from
            val conan = eventuallyNow { account.library().singleOrNull() }
            assertNull(conan.scannedBarcode)
            assertEquals("Conan the Barbarian", conan.comicBook?.series?.name)
            assertEquals(account.boxes.getValue("Long Box 1").id, conan.containerId)
        }
    }

    @Test
    fun testAComicAddedByItsBarcodeIsKnownByItsTitle() = Longbox.serve {
        // Given: one scanned
        val account = seed(scans = mapOf("Batman #1" to Longbox.BATMAN_UPC + "00111"), boxed = emptyMap())
        app {
            signIn()
            click("Long Box 1", substring = true)
            clickDescribed("Manual Lookup")

            // When: checked for by its title and number (FIX-105)
            clickTopmost("Title")
            click("Already In Collection?")
            onNode(hasSetTextAction() and hasText("Title")).revealed().performTextInput("batman")
            click("Batman (2024)")
            onNode(hasSetTextAction() and hasText("Issue #")).revealed().performTextInput("1")
            clickTopmost("Check")
            waitForText("Tap the issue to check for it.")
            clickTopmost("Batman (2024) #1")

            // Then
            waitForText("You own this")
            assertEquals(1, account.library().single().copyCount)
        }
    }
}
