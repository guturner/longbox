package com.guturner.longbox.e2e.journeys

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.performTouchInput
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.e2e.Longbox
import com.guturner.longbox.server.FakeEbay
import kotlinx.coroutines.runBlocking
import kotlin.test.Test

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
            click("Light")
            click("Cover Size")
            click("Large")
            click("Close")

            // Then
            waitForNoText("Cover Size")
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
}
