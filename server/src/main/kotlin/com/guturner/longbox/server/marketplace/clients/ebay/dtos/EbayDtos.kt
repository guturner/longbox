package com.guturner.longbox.server.marketplace.clients.ebay.dtos

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** POST /identity/v1/oauth2/token, client credentials grant. */
@Serializable
data class EbayTokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("expires_in") val expiresInSeconds: Long,
)

/** GET /buy/browse/v1/item_summary/search. Only the fields Longbox shows; the rest are ignored. */
@Serializable
data class EbaySearchResponse(
    val itemSummaries: List<EbayItemSummary> = emptyList(),
    val refinement: EbayRefinement? = null,
)

@Serializable
data class EbayItemSummary(
    val title: String? = null,
    val price: EbayAmount? = null,
    val shippingOptions: List<EbayShippingOption> = emptyList(),
    val buyingOptions: List<String> = emptyList(),
    val condition: String? = null,
    val image: EbayImage? = null,
    val itemWebUrl: String? = null,
    val seller: EbaySeller? = null,
)

@Serializable
data class EbaySeller(val username: String? = null)

@Serializable
data class EbayAmount(
    val value: String,
    val currency: String,
)

@Serializable
data class EbayShippingOption(val shippingCost: EbayAmount? = null)

@Serializable
data class EbayImage(val imageUrl: String? = null)

@Serializable
data class EbayRefinement(val aspectDistributions: List<EbayAspectDistribution> = emptyList())

@Serializable
data class EbayAspectDistribution(
    val localizedAspectName: String? = null,
    val aspectValueDistributions: List<EbayAspectValue> = emptyList(),
)

@Serializable
data class EbayAspectValue(val localizedAspectValue: String? = null)
