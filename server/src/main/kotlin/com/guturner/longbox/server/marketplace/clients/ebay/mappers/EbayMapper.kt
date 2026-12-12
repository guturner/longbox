package com.guturner.longbox.server.marketplace.clients.ebay.mappers

import com.guturner.longbox.domain.marketplace.entities.BuyingOption
import com.guturner.longbox.domain.marketplace.entities.ListingFilters
import com.guturner.longbox.domain.marketplace.entities.MarketplaceListing
import com.guturner.longbox.domain.marketplace.entities.Money
import com.guturner.longbox.server.marketplace.clients.ebay.dtos.EbayAmount
import com.guturner.longbox.server.marketplace.clients.ebay.dtos.EbayItemSummary
import java.math.RoundingMode

object EbayMapper {

    /** Null for a listing without the essentials (title, price, a link to it on eBay). */
    fun asListing(item: EbayItemSummary): MarketplaceListing? {
        val title = item.title?.takeIf { it.isNotBlank() } ?: return null
        val price = item.price?.let(::asMoney) ?: return null
        val url = item.itemWebUrl?.takeIf { it.startsWith("https://") } ?: return null
        return MarketplaceListing(
            title = title,
            price = price,
            shipping = item.shippingOptions.mapNotNull { option -> option.shippingCost?.let(::asMoney) }
                .filter { it.currency == price.currency }
                .minByOrNull { it.minorUnits },
            buyingOptions = item.buyingOptions.mapNotNull(::asBuyingOption).toSet(),
            condition = item.condition,
            numericGrade = ListingFilters.gradeInTitle(title),
            imageUrl = item.image?.imageUrl?.takeIf { it.startsWith("https://") },
            listingUrl = url,
            sellerUsername = item.seller?.username,
        )
    }

    fun asMoney(amount: EbayAmount): Money? = amount.value.toBigDecimalOrNull()
        ?.takeIf { it.signum() >= 0 }
        ?.let { Money(it.setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact(), amount.currency) }

    private fun asBuyingOption(value: String): BuyingOption? = when (value) {
        "FIXED_PRICE" -> BuyingOption.BUY_IT_NOW
        "AUCTION" -> BuyingOption.AUCTION
        "BEST_OFFER" -> BuyingOption.BEST_OFFER
        else -> null
    }
}
