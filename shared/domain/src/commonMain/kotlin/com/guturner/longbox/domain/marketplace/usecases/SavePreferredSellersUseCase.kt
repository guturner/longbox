package com.guturner.longbox.domain.marketplace.usecases

import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.marketplace.repositories.PreferredSellerRepository

/** Saves the account's preferred eBay sellers, in order (FEAT-42); answers the list as the server stored it. */
class SavePreferredSellersUseCase(private val preferredSellerRepository: PreferredSellerRepository) {
    suspend operator fun invoke(sellers: List<String>): Result<List<String>> = preferredSellerRepository.save(sellers)
}
