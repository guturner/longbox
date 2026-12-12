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
        arc.id.sourceName,
    )

    fun asStoryArc(dto: StoryArcDto) = StoryArc(
        StoryArcId.of(dto.id, dto.source),
        dto.name,
        dto.description,
        dto.imageUrl,
    )
}
