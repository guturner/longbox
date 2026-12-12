package com.guturner.longbox.domain.marketplace.entities

/**
 * Which preferred seller has an issue for sale (FEAT-42), for Find on eBay on the pull list. [sellers] are the
 * account's preferred sellers in priority order; the server fills them in from its own copy of the list.
 */
data class SellerLookup(
    val seriesName: String,
    val issueNumber: String,
    val sellers: List<String> = emptyList(),
) {
    /** The copies a pull list buys: this issue, first printing, raw. */
    val asPriceCheck: PriceCheck get() = PriceCheck(seriesName, issueNumber, printing = 1, slab = SlabPreference.RAW)
}
