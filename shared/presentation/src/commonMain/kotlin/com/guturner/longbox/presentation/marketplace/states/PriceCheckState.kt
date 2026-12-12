package com.guturner.longbox.presentation.marketplace.states

import com.guturner.longbox.domain.marketplace.entities.MarketplaceListings
import com.guturner.longbox.domain.marketplace.entities.PriceCheck
import com.guturner.longbox.presentation.common.Loadable

/** The cover picker's choices: a lettered cover, or a variant named in free text. */
sealed interface CoverChoice {
    data class Lettered(val letter: String) : CoverChoice
    data object Variant : CoverChoice

    companion object {
        /** Cover A through H, then Variant: the picker's order. */
        val all: List<CoverChoice> = PriceCheck.COVER_LETTERS.map(::Lettered) + Variant
    }
}

data class PriceCheckState(
    /** "Batman #150", for the dialog's title. */
    val comicTitle: String,
    /** What will be asked for; the dialog edits printing, cover, grade and raw or slabbed. */
    val priceCheck: PriceCheck,
    val coverChoice: CoverChoice,
    /** The variant's name, which the user must give when [coverChoice] is [CoverChoice.Variant]. */
    val variantName: String = "",
    /** Null until the user checks; reset whenever the question changes, so old listings never pass for new ones. */
    val listings: Loadable<MarketplaceListings>? = null,
) {
    /** A variant cover can't be looked up without its name. */
    val canCheck: Boolean get() = coverChoice != CoverChoice.Variant || variantName.isNotBlank()
}
