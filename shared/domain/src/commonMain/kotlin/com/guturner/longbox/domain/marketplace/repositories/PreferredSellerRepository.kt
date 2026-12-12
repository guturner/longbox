package com.guturner.longbox.domain.marketplace.repositories

import com.guturner.longbox.domain.common.Result

/** The account's preferred marketplace sellers, in priority order (FEAT-42), kept on the server for every device. */
interface PreferredSellerRepository {
    suspend fun preferredSellers(): Result<List<String>>

    /** Saves [sellers] as the whole list, in this order, and returns it as the server stored it. */
    suspend fun save(sellers: List<String>): Result<List<String>>
}
