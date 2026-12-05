package com.guturner.longbox.domain.collecting.entities

import com.guturner.longbox.domain.common.StoryArcId

data class StoryArc(
    val id: StoryArcId,
    val name: String,
    val description: String?,
    val imageUrl: String?,
)

data class StoryArcRef(
    val id: StoryArcId,
    val name: String,
)
