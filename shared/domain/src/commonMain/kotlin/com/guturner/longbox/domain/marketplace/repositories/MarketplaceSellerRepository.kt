package com.guturner.longbox.domain.marketplace.repositories

import com.guturner.longbox.domain.common.Result

/**
 * Whether a marketplace seller is worth keeping as a preferred seller (FEAT-42): they have comics for sale. A
 * marketplace's search can't say whether an account exists, only what it has listed, which is what Find on eBay
 * needs anyway.
 */
interface MarketplaceSellerRepository {
    suspend fun sellsComics(seller: String): Result<Boolean>
}
