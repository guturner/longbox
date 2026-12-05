package com.guturner.longbox.contract.crediting.mappers

import com.guturner.longbox.contract.crediting.dtos.ComicBookCreatorDto
import com.guturner.longbox.domain.collecting.entities.CalendarDate
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.crediting.entities.ComicBookCreator

object ComicBookCreatorMapper {
    fun asComicBookCreatorDto(comicBookCreator: ComicBookCreator) = ComicBookCreatorDto(
        comicBookCreator.id.value,
        comicBookCreator.name,
        comicBookCreator.bio,
        comicBookCreator.imageUrl,
        comicBookCreator.birthDate?.toString(),
        comicBookCreator.deathDate?.toString(),
    )

    fun asComicBookCreator(dto: ComicBookCreatorDto) = ComicBookCreator(
        ComicBookCreatorId(dto.id),
        dto.name,
        dto.bio,
        dto.imageUrl,
        dto.birthDate?.let(CalendarDate::parse),
        dto.deathDate?.let(CalendarDate::parse),
    )
}
