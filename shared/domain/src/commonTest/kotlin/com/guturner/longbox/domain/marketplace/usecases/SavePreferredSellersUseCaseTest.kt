package com.guturner.longbox.domain.marketplace.usecases

import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.marketplace.repositories.PreferredSellerRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class SavePreferredSellersUseCaseTest {

    @Test
    fun testTheListIsSavedAsTheServerStoredIt() = runTest {
        // Given: the server lower-cases names
        val sellers = object : PreferredSellerRepository {
            override suspend fun preferredSellers(): Result<List<String>> = Result.Success(emptyList())

            override suspend fun save(sellers: List<String>): Result<List<String>> = Result.Success(sellers.map { it.lowercase() })
        }

        // Then
        assertEquals(Result.Success(listOf("midtown", "mile-high")), SavePreferredSellersUseCase(sellers)(listOf("Midtown", "Mile-High")))
    }
}
