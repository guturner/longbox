package com.guturner.longbox.e2e.journeys

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import com.guturner.longbox.e2e.Longbox
import com.guturner.longbox.server.FakeEbay
import kotlin.test.Test
import kotlin.test.assertTrue

/** Price Check (FEAT-42): what a copy is going for on eBay, asked through the server. */
@OptIn(ExperimentalTestApi::class)
class PriceCheckJourneyTest {
    @Test
    fun testACopyIsPriceCheckedOnEbay() = Longbox.serve {
        seed(boxed = emptyMap())
        ebay.listings += FakeEbay.Listing("Batman #1 2011 Court of Owls NM", "24.99")
        ebay.listings += FakeEbay.Listing("Batman #1 (2011) Capullo cover", "19.50", seller = "owlcomics")
        app {
            // Given: one copy picked in the library
            signIn()
            clickDescribed("Menu")
            click("Show All Comics")
            onAllNodes(hasText("Batman (2024)"))[0].performTouchInput { longClick() }
            waitForText("1 selected")

            // When: Price Check is chosen for it
            clickDescribed("Choose selection action")
            clickTopmost("Price Check")
            onAllNodes(hasText("Price Check")).fetchSemanticsNodes().takeIf { it.isNotEmpty() }?.let { clickTopmost("Price Check") }

            // Then: eBay is asked, and its listings shown
            waitForText("Price Check ·", substring = true)
            waitForText("Check eBay", substring = true).let { click("Check eBay", substring = true) }
            waitForText("24.99", substring = true)
            assertTrue(ebay.requests.any { it.url.encodedPath.endsWith("/item_summary/search") })

            // When: narrowed to a slabbed near-mint second printing of another cover, and asked again
            click("2nd")
            click("NM")
            click("Slabbed")
            click("A ▾")
            click("Variant")
            waitForText("Required")
            typeInDialog("1:25 Capullo")
            click("Check eBay", substring = true)

            // Then: none of the listings is a slabbed copy of that variant
            waitForText("Nothing matching is for sale right now.")
            click("Done")
        }
    }
}
