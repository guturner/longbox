package com.guturner.longbox.contract.collecting.mappers

import com.guturner.longbox.contract.collecting.dtos.ComicBookSeriesSummaryDto
import com.guturner.longbox.contract.crediting.dtos.ComicBookPublisherDto
import com.guturner.longbox.contract.sorting.dtos.StoryArcRefDto
import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher

object CatalogSearchMapper {

    fun asComicBookPublisherDto(publisher: ComicBookPublisher) = ComicBookPublisherDto(publisher.id.value, publisher.name)

    fun asComicBookPublisher(dto: ComicBookPublisherDto) = ComicBookPublisher(PublisherId(dto.id), dto.name)

    fun asComicBookSeriesSummaryDto(series: ComicBookSeriesSummary) = ComicBookSeriesSummaryDto(
        id = series.id.value,
        displayName = series.displayName,
        publisher = asComicBookPublisherDto(series.publisher),
        yearBegan = series.yearBegan,
        issueCount = series.issueCount,
    )

    fun asComicBookSeriesSummary(dto: ComicBookSeriesSummaryDto) = ComicBookSeriesSummary(
        id = ComicBookSeriesId(dto.id),
        displayName = dto.displayName,
        publisher = asComicBookPublisher(dto.publisher),
        yearBegan = dto.yearBegan,
        issueCount = dto.issueCount,
    )

    fun asStoryArcRefDto(arc: StoryArcRef) = StoryArcRefDto(arc.id.value, arc.name, arc.id.sourceName)

    fun asStoryArcRef(dto: StoryArcRefDto) = StoryArcRef(StoryArcId.of(dto.id, dto.source), dto.name)
}
