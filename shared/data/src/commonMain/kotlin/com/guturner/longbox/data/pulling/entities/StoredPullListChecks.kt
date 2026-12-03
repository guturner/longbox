package com.guturner.longbox.data.pulling.entities

import kotlinx.serialization.Serializable

/** Map of ISO week-start string (e.g. "2026-11-23") → set of checked comic ID longs. */
@Serializable
data class StoredPullListChecks(
    val weeks: Map<String, List<Long>> = emptyMap()
)
