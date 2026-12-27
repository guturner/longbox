package com.guturner.longbox.ui.marketplace

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.marketplace.entities.BuyingOption
import com.guturner.longbox.domain.marketplace.entities.ComicBookGrade
import com.guturner.longbox.domain.marketplace.entities.MarketplaceListing
import com.guturner.longbox.domain.marketplace.entities.MarketplaceListings
import com.guturner.longbox.domain.marketplace.entities.MarketplaceSearch
import com.guturner.longbox.domain.marketplace.entities.Money
import com.guturner.longbox.domain.marketplace.entities.PreferredListing
import com.guturner.longbox.domain.marketplace.entities.PriceCheck
import com.guturner.longbox.domain.marketplace.entities.SellerLookup
import com.guturner.longbox.domain.marketplace.repositories.ComicBookMarketplaceLinkRepository
import com.guturner.longbox.domain.marketplace.repositories.ComicBookMarketplaceRepository
import com.guturner.longbox.domain.marketplace.usecases.PriceCheckComicBookUseCase
import com.guturner.longbox.presentation.marketplace.views.PriceCheckViewModel
import com.guturner.longbox.ui.FakePlatform
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.awaitText
import com.guturner.longbox.ui.click
import com.guturner.longbox.ui.copyOf
import com.guturner.longbox.ui.issue
import com.guturner.longbox.ui.marketplace.PriceCheckDialog
import kotlin.test.Test
import kotlin.test.assertEquals

/** Price Check with the real view model, over a marketplace that answers as told. */
@OptIn(ExperimentalTestApi::class)
class PriceCheckDialogTest {

    private fun listing(
        title: String,
        buying: BuyingOption,
        shippingCents: Long?,
    ) = MarketplaceListing(
        title,
        Money(500, "USD"),
        shippingCents?.let { Money(it, "USD") },
        setOf(buying),
        condition = null,
        numericGrade = null,
        imageUrl = null,
        listingUrl = "https://ebay.test/$title",
    )

    private var answer: Result<MarketplaceListings> = Result.Success(
        MarketplaceListings(
            listOf(
                listing("cheap", BuyingOption.BUY_IT_NOW, shippingCents = 0),
                listing("bid", BuyingOption.AUCTION, shippingCents = 450),
                listing("offer", BuyingOption.BEST_OFFER, shippingCents = null),
            ),
            gradeMatched = false,
            fetchedAtEpochMillis = 0,
        ),
    )
    private val marketplace = object : ComicBookMarketplaceRepository {
        override suspend fun findListings(priceCheck: PriceCheck): Result<MarketplaceListings> = answer

        override suspend fun findPreferredListing(lookup: SellerLookup): Result<PreferredListing?> = Result.Success(null)
    }
    private val links = object : ComicBookMarketplaceLinkRepository {
        override val name = "eBay"

        override fun searchLink(search: MarketplaceSearch) = "https://ebay.test/search"

        override fun soldListingsLink(search: MarketplaceSearch) = "https://ebay.test/sold"
    }
    private val opened = mutableListOf<String>()
    private val browser = object : UriHandler {
        override fun openUri(uri: String) {
            opened += uri
        }
    }

    private fun ComposeUiTest.showDialog() {
        val viewModel = PriceCheckViewModel(PriceCheckComicBookUseCase(marketplace), copyOf(issue("Batman", 1)), links)
        setContent {
            CompositionLocalProvider(LocalPlatform provides FakePlatform(), LocalUriHandler provides browser) { PriceCheckDialog(viewModel, onDismiss = {}) }
        }
    }

    private fun ComposeUiTest.tap(text: String) {
        awaitText(text).performScrollTo().performClick()
    }

    @Test
    fun testListingsSayWhatTheyCostAndHowTheyreSoldAndOpenOnEbay() = runComposeUiTest {
        // Given
        showDialog()

        // When: a grade the sellers didn't give
        tap(ComicBookGrade.NEAR_MINT.abbreviation)
        tap("Check eBay")

        // Then
        awaitText("Sellers didn't give grades for these, so every condition is shown.").assertExists()
        listOf("$5.00 · free shipping", "$5.00 · + $4.50 shipping · auction", "$5.00 · or best offer").forEach { awaitText(it).assertExists() }

        // When
        tap("bid")
        tap("See what it sold for on eBay")

        // Then
        assertEquals(listOf("https://ebay.test/bid", "https://ebay.test/sold"), opened)
    }

    @Test
    fun testAVariantNeedsItsName() = runComposeUiTest {
        // Given
        showDialog()

        // When
        onNode(hasText("▾", substring = true)).performClick()
        click("Variant")

        // Then
        awaitText("Required").assertExists()
        onNodeWithText("Check eBay").assertIsNotEnabled()

        // When
        onNodeWithText("Variant name").performTextInput("1:25 Ratio")

        // Then
        onNodeWithText("Check eBay").assertIsEnabled()
    }

    @Test
    fun testEbayOutOfReachSaysSo() = runComposeUiTest {
        // Given
        answer = Result.Failure(ApplicationError.Offline)
        showDialog()

        // When
        tap("Check eBay")

        // Then
        awaitText("Can't reach the server. Is Tailscale connected?").assertExists()
    }

    @Test
    fun testOrdinals() {
        assertEquals(listOf("1st", "2nd", "3rd", "4th", "11th", "12th", "21st"), listOf(1, 2, 3, 4, 11, 12, 21).map(::ordinalLabel))
    }
}
