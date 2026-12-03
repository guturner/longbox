package com.guturner.longbox.data.session.entities

import kotlinx.serialization.Serializable

@Serializable
data class PendingChangeOutbox(
    val changes: List<PendingChange> = emptyList()
)
