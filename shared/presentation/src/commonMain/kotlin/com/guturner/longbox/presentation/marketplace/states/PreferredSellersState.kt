package com.guturner.longbox.presentation.marketplace.states

import com.guturner.longbox.domain.marketplace.entities.SellerNames
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.UiMessage

data class PreferredSellersState(
    /** The list in priority order, as shown: reordering moves rows here before it's saved. */
    val sellers: Loadable<List<String>> = Loadable.Loading,
    /** What's typed in the "add a seller" box. */
    val draft: String = "",
    /** Why the last add or save didn't happen; cleared by the next change. */
    val message: UiMessage? = null,
) {
    val isFull: Boolean get() = ((sellers as? Loadable.Ready)?.value?.size ?: 0) >= SellerNames.MAX_SELLERS
}
