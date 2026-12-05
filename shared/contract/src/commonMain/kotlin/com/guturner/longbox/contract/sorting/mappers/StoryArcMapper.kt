package com.guturner.longbox.contract.sorting.mappers

import com.guturner.longbox.contract.sorting.dtos.StoryArcDto
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.common.StoryArcId

object StoryArcMapper {
    fun asStoryArcDto(arc: StoryArc) = StoryArcDto(
        arc.id.value,
        arc.name,
        arc.description,
        arc.imageUrl,
    )

    fun asStoryArc(dto: StoryArcDto) = StoryArc(
        StoryArcId(dto.id),
        dto.name,
        dto.description,
        dto.imageUrl,
    )
}
