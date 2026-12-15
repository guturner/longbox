package com.guturner.longbox.contract.collecting.mappers

import com.guturner.longbox.contract.collecting.dtos.CharacterRefDto
import com.guturner.longbox.contract.collecting.dtos.ComicBookDto
import com.guturner.longbox.contract.collecting.dtos.ComicBookSeriesDto
import com.guturner.longbox.contract.collecting.mappers.ComicBookCoverMapper.asComicBookCover
import com.guturner.longbox.contract.collecting.mappers.ComicBookCoverMapper.asComicBookCoverDto
import com.guturner.longbox.contract.crediting.dtos.ComicBookCreatorCreditDto
import com.guturner.longbox.contract.crediting.dtos.ComicBookCreatorRefDto
import com.guturner.longbox.contract.crediting.dtos.ComicBookPublisherDto
import com.guturner.longbox.domain.collecting.entities.CharacterRef
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookIssueNumber
import com.guturner.longbox.domain.collecting.entities.ComicBookSeries
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.CharacterId
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.crediting.constants.ComicBookCreatorRole
import com.guturner.longbox.domain.crediting.entities.ComicBookCreatorCredit
import com.guturner.longbox.domain.crediting.entities.ComicBookCreatorRef
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher

object ComicBookMapper {
    fun asComicBookDto(comicBook: ComicBook): ComicBookDto = ComicBookDto(
        id = comicBook.id.value,
        publisher = ComicBookPublisherDto(comicBook.publisher.id.value, comicBook.publisher.name),
        series = with(comicBook.series) { ComicBookSeriesDto(id.value, name, sortName, volume, yearBegan) },
        issueNumber = comicBook.issueNumber.raw,
        title = comicBook.title,
        coverDate = comicBook.coverDate?.toString(),
        storeDate = comicBook.storeDate?.toString(),
        summary = comicBook.summary,
        coverA = asComicBookCoverDto(comicBook.coverA),
        variantCovers = comicBook.variantCovers.map(::asComicBookCoverDto),
        credits = comicBook.credits.map { credit ->
            ComicBookCreatorCreditDto(
                ComicBookCreatorRefDto(credit.comicBookCreator.id.value, credit.comicBookCreator.name),
                credit.roles.map { it.name },
            )
        },
        storyArcs = comicBook.storyArcs.map(CatalogSearchMapper::asStoryArcRefDto),
        upc = comicBook.upc,
        characters = comicBook.characters?.map(::asCharacterRefDto),
    )

    fun asComicBook(dto: ComicBookDto): ComicBook = ComicBook(
        id = ComicBookId(dto.id),
        publisher = ComicBookPublisher(PublisherId(dto.publisher.id), dto.publisher.name),
        series = with(dto.series) { ComicBookSeries(ComicBookSeriesId(id), name, sortName, volume, yearBegan) },
        issueNumber = ComicBookIssueNumber(dto.issueNumber),
        title = dto.title,
        coverDate = dto.coverDate?.let(CalendarDate::parse),
        storeDate = dto.storeDate?.let(CalendarDate::parse),
        summary = dto.summary,
        coverA = asComicBookCover(dto.coverA),
        variantCovers = dto.variantCovers.map(::asComicBookCover),
        credits = dto.credits.map { credit ->
            ComicBookCreatorCredit(
                comicBookCreator = ComicBookCreatorRef(
                    ComicBookCreatorId(credit.comicBookCreator.id),
                    credit.comicBookCreator.name,
                ),
                roles = credit.roles.mapNotNull { role -> ComicBookCreatorRole.entries.firstOrNull { it.name == role } }.toSet(),
            )
        },
        storyArcs = dto.storyArcs.map(CatalogSearchMapper::asStoryArcRef),
        upc = dto.upc,
        characters = dto.characters?.map(::asCharacterRef),
    )

    fun asCharacterRefDto(character: CharacterRef) = CharacterRefDto(character.id.value, character.name, character.id.sourceName)

    fun asCharacterRef(dto: CharacterRefDto) = CharacterRef(CharacterId.of(dto.id, dto.source), dto.name)
}
