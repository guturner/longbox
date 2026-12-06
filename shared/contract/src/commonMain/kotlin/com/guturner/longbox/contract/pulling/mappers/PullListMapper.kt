package com.guturner.longbox.contract.pulling.mappers

import com.guturner.longbox.contract.pulling.dtos.PullListEntryDto
import com.guturner.longbox.contract.pulling.dtos.SeriesExclusionDto
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.SeriesExclusion
import com.guturner.longbox.domain.pulling.entities.key

object PullListMapper {

    fun asPullListEntryDto(entry: PullListEntry): PullListEntryDto = when (entry) {
        is PullListEntry.ByPublisher -> PullListEntryDto.Publisher(
            name = entry.publisherName,
            excludedSeries = entry.excludedSeries.map { SeriesExclusionDto(it.seriesId.value, it.seriesName) },
        )

        is PullListEntry.BySeries -> PullListEntryDto.Series(
            id = entry.comicBookSeriesId.value,
            name = entry.seriesName,
            publisherName = entry.publisherName,
            fromIssue = entry.fromIssue,
            toIssue = entry.toIssue,
        )
    }

    fun asPullListEntry(dto: PullListEntryDto): PullListEntry = when (dto) {
        is PullListEntryDto.Publisher -> PullListEntry.ByPublisher(
            publisherName = dto.name,
            excludedSeries = dto.excludedSeries.map { SeriesExclusion(ComicBookSeriesId(it.id), it.name) },
        )

        is PullListEntryDto.Series -> PullListEntry.BySeries(
            comicBookSeriesId = ComicBookSeriesId(dto.id),
            seriesName = dto.name,
            publisherName = dto.publisherName,
            fromIssue = dto.fromIssue,
            toIssue = dto.toIssue,
        )
    }

    /** The entry's [PullListEntry.key]: entries with the same key replace each other. */
    fun keyOf(dto: PullListEntryDto): String = asPullListEntry(dto).key
}
