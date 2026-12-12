package com.guturner.longbox.server.marketplace.services

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.marketplace.entities.MarketplaceListings
import com.guturner.longbox.domain.marketplace.entities.PreferredListing
import com.guturner.longbox.domain.marketplace.entities.PriceCheck
import com.guturner.longbox.domain.marketplace.entities.SellerLookup
import com.guturner.longbox.domain.marketplace.repositories.ComicBookMarketplaceRepository
import com.guturner.longbox.domain.marketplace.repositories.MarketplaceSellerRepository
import com.guturner.longbox.server.marketplace.persistence.PreferredSellerStore
import kotlinx.coroutines.test.runTest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MarketplaceServiceTest {

    private val user = UUID.fromString("00000000-0000-0000-0000-000000000001")

    private val store = object : PreferredSellerStore {
        var stored = listOf("tfaw")
        override suspend fun list(userId: UUID): List<String> = stored
        override suspend fun replace(
            userId: UUID,
            sellers: List<String>,
        ): List<String> {
            stored = sellers
            return sellers
        }
    }

    /** Sells comics unless named in [noComics]; fails for everyone when [down]. */
    private val sellerCheck = object : MarketplaceSellerRepository {
        val checked = mutableListOf<String>()
        val noComics = mutableSetOf("ghost-seller")
        var down = false
        override suspend fun sellsComics(seller: String): Result<Boolean> {
            checked += seller
            if (down) return Result.Failure(ApplicationError.InvalidInput("eBay isn't answering right now."))
            return Result.Success(seller !in noComics)
        }
    }

    private val marketplace = object : ComicBookMarketplaceRepository {
        override suspend fun findListings(priceCheck: PriceCheck): Result<MarketplaceListings> = error("not needed")
        override suspend fun findPreferredListing(lookup: SellerLookup): Result<PreferredListing?> =
            Result.Success(PreferredListing(lookup.sellers.first(), "https://www.ebay.com/itm/1"))
    }

    private val service = MarketplaceService(marketplace, sellerCheck, store)

    @Test
    fun testOnlyNewlyAddedSellersAreChecked() = runTest {
        // Given / When: tfaw is already on the list
        val saved = service.savePreferredSellers(user, listOf("tfaw", "mycomicshop"))

        // Then: one eBay call, for the new name
        assertEquals(Result.Success(listOf("tfaw", "mycomicshop")), saved)
        assertEquals(listOf("mycomicshop"), sellerCheck.checked)
    }

    @Test
    fun testASellerWithNoComicsIsRefusedAndNothingIsSaved() = runTest {
        // Given / When
        val saved = service.savePreferredSellers(user, listOf("tfaw", "ghost-seller"))

        // Then
        assertEquals(Result.Failure(MarketplaceService.noComicsFrom("ghost-seller")), saved)
        assertEquals(listOf("tfaw"), store.stored)
    }

    @Test
    fun testReorderingChecksNobody() = runTest {
        // Given
        store.stored = listOf("tfaw", "mycomicshop")

        // When: dragged into a new order, in another case
        service.savePreferredSellers(user, listOf("MyComicShop", "tfaw"))

        // Then
        assertTrue(sellerCheck.checked.isEmpty())
        assertEquals(listOf("MyComicShop", "tfaw"), store.stored)
    }

    @Test
    fun testEbayDownSavesTheNameUnchecked() = runTest {
        // Given
        sellerCheck.down = true

        // When
        val saved = service.savePreferredSellers(user, listOf("tfaw", "mycomicshop"))

        // Then: an outage doesn't stop the user editing their list
        assertEquals(Result.Success(listOf("tfaw", "mycomicshop")), saved)
    }

    @Test
    fun testWithoutMarketplaceKeysNamesAreSavedUnchecked() = runTest {
        // Given
        val unconfigured = MarketplaceService(marketplace = null, sellerCheck = null, store = store)

        // When / Then
        assertEquals(Result.Success(listOf("ghost-seller")), unconfigured.savePreferredSellers(user, listOf("ghost-seller")))
        assertEquals(Result.Failure(MarketplaceService.NOT_CONFIGURED), unconfigured.findListings(PriceCheck("Batman", "150")))
        assertEquals(Result.Success(null), unconfigured.findPreferredListing(user, SellerLookup("Batman", "150")))
    }

    @Test
    fun testInvalidNamesAreRefusedBeforeAskingEbay() = runTest {
        // Given / When
        val saved = service.savePreferredSellers(user, listOf("bad|seller"))

        // Then
        assertEquals(Result.Failure(MarketplaceService.badSeller("bad|seller")), saved)
        assertTrue(sellerCheck.checked.isEmpty())
    }

    @Test
    fun testPreferredListingUsesTheStoredOrder() = runTest {
        // Given
        store.stored = listOf("mycomicshop", "tfaw")

        // When / Then
        assertEquals(
            Result.Success(PreferredListing("mycomicshop", "https://www.ebay.com/itm/1")),
            service.findPreferredListing(user, SellerLookup("Batman", "150")),
        )
    }
}
