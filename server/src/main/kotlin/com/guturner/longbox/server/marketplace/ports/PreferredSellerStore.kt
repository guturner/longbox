package com.guturner.longbox.server.marketplace.ports

import java.util.UUID

/** The account's preferred eBay sellers (FEAT-42), in the order the user listed them. */
interface PreferredSellerStore {
    suspend fun list(userId: UUID): List<String>

    /** Replaces the whole list, all or nothing, and returns it as stored. Names must already be valid and distinct. */
    suspend fun replace(
        userId: UUID,
        sellers: List<String>,
    ): List<String>
}
