package com.guturner.longbox.e2e.journeys

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasParent
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.performTouchInput
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.e2e.Longbox
import com.guturner.longbox.server.FakeEbay
import kotlinx.coroutines.runBlocking
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Narrowing the library by who made a comic and what's in it, and the app's own settings. */
@OptIn(ExperimentalTestApi::class)
class FiltersAndSettingsJourneyTest {
    @Test
    fun testTheLibraryIsNarrowedByEachKindOfFilter() = Longbox.serve {
        seed()
        app {
            // Given
            signIn()
            clickDescribed("Menu")
            click("Show All Comics")
            waitForText("Longbox · 3")

            // When: the writer's filter picks Scott Snyder
            clickDescribed("Filter")
            click("Writer")
            waitForText("Filter by Writer")
            click("Scott Snyder")
            waitForText("✓ Scott Snyder")
            click("Done")

            // Then: the filter shows it's in use
            clickDescribed("Filter")
            click("Writer (1)")
            click("Done")

            // When: every other kind of filter is looked at
            for (kind in listOf("Artist", "Event", "Character", "Publisher")) {
                clickDescribed("Filter")
                click(kind)
                waitForText("Filter by $kind")
                click("Done")
                waitForNoText("Filter by $kind")
            }
        }
    }

    /** Whether the radio button beside [label] is the one filled in. */
    private fun ComposeUiTest.isChosen(label: String) = onAllNodes(isSelected() and hasParent(hasText(label))).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun testTheThemeAndCoverSizeAreChosenInSettings() = Longbox.serve {
        seed()
        app {
            // Given
            signIn()
            clickDescribed("Settings")
            waitForText("Cover Size")

            // When: the theme is set to dark, then the covers made large
            click("Theme")
            click("Dark")
            click("Cover Size")
            click("Large")
            click("Close")
            waitForNoText("Cover Size")

            // Then: they're what's chosen when Settings is opened again
            clickDescribed("Settings")
            click("Theme")
            waitUntil(timeoutMillis = 30_000) { isChosen("Dark") && !isChosen("System") }
            click("Cover Size")
            waitUntil(timeoutMillis = 30_000) { isChosen("Large") && !isChosen("Medium") }
        }
    }

    @Test
    fun testPreferredEbaySellersAreAddedReorderedAndRemoved() = Longbox.serve {
        val account = seed()
        // Both sellers have comics for sale, so eBay knows them
        ebay.listings += FakeEbay.Listing("Batman #1", "9.99", seller = "owlcomics")
        ebay.listings += FakeEbay.Listing("Batman #1", "8.99", seller = "gothamgems")
        app {
            // Given
            signIn()
            clickDescribed("Settings")
            click("Marketplace")
            waitForText("Preferred eBay sellers")

            // When: two sellers are added
            for (seller in listOf("owlcomics", "gothamgems")) {
                typeInDialog(seller, clear = true)
                clickTopmost("Add")
                waitForText(seller, substring = true)
            }

            // When: the second is dragged above the first
            val handle = waitForDescription("Drag to reorder gothamgems")
            handle.performTouchInput {
                down(center)
                moveBy(Offset(0f, -40f))
                advanceEventTime(50)
                moveBy(Offset(0f, -60f))
                up()
            }

            // Then: saved in that order
            eventuallyNow<Any> {
                runBlocking { account.phone.preferredSellerRepository.preferredSellers() }
                    .let { it as? Result.Success }?.value?.takeIf { it == listOf("gothamgems", "owlcomics") }
            }

            // When: one is removed
            clickDescribed("Remove owlcomics")

            // Then
            eventuallyNow<Any> {
                runBlocking { account.phone.preferredSellerRepository.preferredSellers() }
                    .let { it as? Result.Success }?.value?.takeIf { it == listOf("gothamgems") }
            }
        }
    }

    @Test
    fun testADebugDumpHasTheLogTheApiMonitorAndTheServersHealth() = Longbox.serve {
        seed()
        val platform = TestPlatform(googleToken(Longbox.OWNER))
        app(platform) {
            // Given
            signIn()
            clickDescribed("Settings")
            click("Debug Tools")

            // When
            click("Debug Dump")
            waitForText("Saved longbox-debug-", substring = true)
        }

        // Then: all of it from the real server, and no trace of who's signed in
        val files = ZipInputStream(platform.saved.values.single().inputStream()).use { zip ->
            generateSequence { zip.nextEntry }.associate { it.name to zip.readBytes().decodeToString() }
        }
        assertTrue("\"reachable\": true" in files.getValue("server-diagnostics.json"), files["server-diagnostics.json"])
        assertTrue("\"provider\": \"metron\"" in files.getValue("api-monitor.json"), files["api-monitor.json"])
        assertTrue("GET /api/v1/collection → 200" in files.getValue("app-logs.txt"), files["app-logs.txt"])
        assertTrue("Database: connected" in files.getValue("summary.md"), files["summary.md"])
        assertFalse(files.values.any { Longbox.OWNER in it })
        assertFalse(files.values.any { Regex("Bearer (?!\\$)").containsMatchIn(it) })
    }
}
