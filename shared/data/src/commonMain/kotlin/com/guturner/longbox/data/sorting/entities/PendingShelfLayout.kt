package com.guturner.longbox.data.sorting.entities

import kotlinx.serialization.Serializable

/**
 * A shelf layout saved on this device that the server hasn't confirmed yet (index i is slot i,
 * null is an empty slot). [onlyIfUnarranged] marks one carried over from before layouts synced.
 */
@Serializable
data class PendingShelfLayout(
    val slots: List<String?>,
    val onlyIfUnarranged: Boolean = false,
)
