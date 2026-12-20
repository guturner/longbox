package com.guturner.longbox.contract.pulling.mappers

import com.guturner.longbox.contract.pulling.dtos.PullListChangeDto
import com.guturner.longbox.contract.pulling.dtos.PullListEntryDto
import com.guturner.longbox.contract.pulling.dtos.PullListMarkDto
import com.guturner.longbox.contract.pulling.dtos.PullListResponse
import com.guturner.longbox.contract.pulling.dtos.SeriesExclusionDto
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.pulling.constants.PullListMarkKind
import com.guturner.longbox.domain.pulling.entities.PullList
import com.guturner.longbox.domain.pulling.entities.PullListChange
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.PullListMark
import com.guturner.longbox.domain.pulling.entities.SeriesExclusion
import com.guturner.longbox.domain.pulling.entities.key
import com.guturner.longbox.contract.pulling.dtos.PullListMarkKind as PullListMarkKindDto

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

    fun asPullListResponse(pullList: PullList): PullListResponse = PullListResponse(
        entries = pullList.entries.map(::asPullListEntryDto),
        marks = pullList.marks.map(::asPullListMarkDto),
    )

    /** Null when a mark's week isn't a date. */
    fun asPullList(response: PullListResponse): PullList? = PullList(
        entries = response.entries.map(::asPullListEntry),
        marks = response.marks.map { asPullListMark(it) ?: return null },
    )

    fun asPullListMarkDto(mark: PullListMark): PullListMarkDto = PullListMarkDto(
        weekStart = mark.weekStart.toString(),
        comicBookId = mark.comicBookId.value,
        kind = PullListMarkKindDto.valueOf(mark.kind.name),
    )

    /** Null when [dto]'s week isn't a date. */
    fun asPullListMark(dto: PullListMarkDto): PullListMark? = CalendarDate.parse(dto.weekStart)?.let { weekStart ->
        PullListMark(weekStart, ComicBookId(dto.comicBookId), PullListMarkKind.valueOf(dto.kind.name))
    }

    fun asPullListChangeDto(change: PullListChange): PullListChangeDto = when (change) {
        is PullListChange.AddEntry -> PullListChangeDto.AddEntry(asPullListEntryDto(change.entry))
        is PullListChange.RemoveEntry -> PullListChangeDto.RemoveEntry(asPullListEntryDto(change.entry))
        is PullListChange.Mark -> PullListChangeDto.Mark(asPullListMarkDto(change.mark), change.marked)
    }

    /** Null when a mark's week isn't a date. */
    fun asPullListChange(dto: PullListChangeDto): PullListChange? = when (dto) {
        is PullListChangeDto.AddEntry -> PullListChange.AddEntry(asPullListEntry(dto.entry))
        is PullListChangeDto.RemoveEntry -> PullListChange.RemoveEntry(asPullListEntry(dto.entry))
        is PullListChangeDto.Mark -> asPullListMark(dto.mark)?.let { PullListChange.Mark(it, dto.marked) }
    }
}
