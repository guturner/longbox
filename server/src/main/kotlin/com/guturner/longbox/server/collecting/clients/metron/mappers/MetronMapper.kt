package com.guturner.longbox.server.collecting.clients.metron.mappers

import com.guturner.longbox.domain.collecting.entities.CharacterRef
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.collecting.entities.ComicBookIssueNumber
import com.guturner.longbox.domain.collecting.entities.ComicBookSeries
import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.CharacterId
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.crediting.constants.ComicBookCreatorRole
import com.guturner.longbox.domain.crediting.entities.ComicBookCreator
import com.guturner.longbox.domain.crediting.entities.ComicBookCreatorCredit
import com.guturner.longbox.domain.crediting.entities.ComicBookCreatorRef
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronArc
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronCreator
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronGeneric
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronIssue
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronIssueListItem
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronSeriesListItem

/** Metron DTO -> domain. Anti-corruption layer: Metron's shape stops here. */
object MetronMapper {

    fun asComicBook(issue: MetronIssue): ComicBook = ComicBook(
        id = ComicBookId(issue.id),
        publisher = ComicBookPublisher(PublisherId(issue.publisher.id), issue.publisher.name),
        series = ComicBookSeries(
            id = ComicBookSeriesId(issue.series.id),
            name = issue.series.name,
            sortName = issue.series.sortName.ifBlank { issue.series.name },
            volume = issue.series.volume,
            yearBegan = issue.series.yearBegan,
        ),
        issueNumber = ComicBookIssueNumber(issue.number),
        title = issue.name.firstOrNull()?.takeIf { it.isNotBlank() } ?: issue.title.takeIf { it.isNotBlank() },
        coverDate = issue.coverDate?.let(CalendarDate::parse),
        storeDate = issue.storeDate?.let(CalendarDate::parse),
        summary = issue.desc.takeIf { it.isNotBlank() },
        coverA = ComicBookCover("Cover A", issue.image, issue.upc.ifBlank { null }),
        variantCovers = issue.variants.mapIndexed { index, variant ->
            ComicBookCover(
                name = variant.name.ifBlank { "Variant ${index + 1}" },
                imageUrl = variant.image,
                upc = variant.upc.ifBlank { null },
            )
        },
        credits = issue.credits
            .groupBy { it.id }
            .map { (id, credits) ->
                ComicBookCreatorCredit(
                    comicBookCreator = ComicBookCreatorRef(ComicBookCreatorId(id), credits.first().creator),
                    roles = credits.flatMap { it.role }.map { ComicBookCreatorRole.fromCatalogName(it.name) }.toSet(),
                )
            },
        storyArcs = issue.arcs.map { StoryArcRef(StoryArcId(it.id), it.name) },
        upc = issue.upc.ifBlank { null },
        // Always a list from an issue's own record, so a comic fetched from now on is never "not looked up" (FEAT-49).
        characters = issue.characters.distinctBy { it.id }.map { CharacterRef(CharacterId(it.id), it.name) }.sortedBy { it.name.lowercase() },
    )

    /** List results lack credits and publisher, so the caller supplies the publisher it filtered by. */
    fun asReleaseComic(
        item: MetronIssueListItem,
        publisher: ComicBookPublisher,
    ): ComicBook = ComicBook(
        id = ComicBookId(item.id),
        publisher = publisher,
        series = ComicBookSeries(ComicBookSeriesId(item.series.id), item.series.name, item.series.name, item.series.volume, item.series.yearBegan),
        issueNumber = ComicBookIssueNumber(item.number),
        title = null,
        coverDate = item.coverDate?.let(CalendarDate::parse),
        storeDate = item.storeDate?.let(CalendarDate::parse),
        summary = null,
        coverA = ComicBookCover("Cover A", item.image, null),
        variantCovers = emptyList(),
        credits = emptyList(),
        storyArcs = emptyList(),
        upc = null,
    )

    fun asPublisher(dto: MetronGeneric) = ComicBookPublisher(PublisherId(dto.id), dto.name)

    /** Returns null when Metron leaves the publisher out, since a pull list entry needs one. */
    fun asSeriesSummary(item: MetronSeriesListItem): ComicBookSeriesSummary? {
        val publisher = item.publisher?.let(::asPublisher) ?: return null
        return ComicBookSeriesSummary(
            id = ComicBookSeriesId(item.id),
            displayName = item.series,
            publisher = publisher,
            yearBegan = item.yearBegan,
            issueCount = item.issueCount,
        )
    }

    fun asCreator(dto: MetronCreator) = ComicBookCreator(
        id = ComicBookCreatorId(dto.id),
        name = dto.name,
        bio = dto.desc.takeIf { it.isNotBlank() },
        imageUrl = dto.image,
        birthDate = dto.birth?.let(CalendarDate::parse),
        deathDate = dto.death?.let(CalendarDate::parse),
    )

    fun asStoryArcRef(dto: MetronGeneric) = StoryArcRef(StoryArcId(dto.id), dto.name)

    fun asStoryArc(dto: MetronArc) = StoryArc(
        id = StoryArcId(dto.id),
        name = dto.name,
        description = dto.desc.takeIf { it.isNotBlank() },
        imageUrl = dto.image,
    )
}
