package com.guturner.longbox.contract.collecting.mappers

import com.guturner.longbox.contract.collecting.dtos.ComicBookCoverDto
import com.guturner.longbox.domain.collecting.entities.ComicBookCover

object ComicBookCoverMapper {
    fun asComicBookCoverDto(comicBookCover: ComicBookCover) = ComicBookCoverDto(
        comicBookCover.name,
        comicBookCover.imageUrl,
        comicBookCover.upc,
    )

    fun asComicBookCover(dto: ComicBookCoverDto) = ComicBookCover(
        dto.name,
        dto.imageUrl,
        dto.upc,
    )
}
