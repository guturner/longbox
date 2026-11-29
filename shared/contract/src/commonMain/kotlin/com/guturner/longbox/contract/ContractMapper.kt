package com.guturner.longbox.contract

import com.guturner.longbox.domain.model.CalendarDate
import com.guturner.longbox.domain.model.CollectionEntry
import com.guturner.longbox.domain.model.Comic
import com.guturner.longbox.domain.model.ComicId
import com.guturner.longbox.domain.model.Container
import com.guturner.longbox.domain.model.ContainerId
import com.guturner.longbox.domain.model.ContainerKind
import com.guturner.longbox.domain.model.ContainerLabel
import com.guturner.longbox.domain.model.ContainerLogoSlug
import com.guturner.longbox.domain.model.LabelTextPosition
import com.guturner.longbox.domain.model.Cover
import com.guturner.longbox.domain.model.Creator
import com.guturner.longbox.domain.model.CreatorId
import com.guturner.longbox.domain.model.CreatorRef
import com.guturner.longbox.domain.model.CreatorRole
import com.guturner.longbox.domain.model.Credit
import com.guturner.longbox.domain.model.EntryId
import com.guturner.longbox.domain.model.EntryState
import com.guturner.longbox.domain.model.IssueNumber
import com.guturner.longbox.domain.model.Publisher
import com.guturner.longbox.domain.model.PublisherId
import com.guturner.longbox.domain.model.Series
import com.guturner.longbox.domain.model.SeriesId
import com.guturner.longbox.domain.model.StoryArc
import com.guturner.longbox.domain.model.StoryArcId
import com.guturner.longbox.domain.model.StoryArcRef

/**
 * Domain <-> wire mapping, in the spirit of the asX/asXDTO mappers in queuehaven,
 * returning null instead of Optional.empty() when the input can't be mapped.
 */
object ContractMapper {

    fun asComicDto(comic: Comic): ComicDto = ComicDto(
        id = comic.id.value,
        publisher = PublisherDto(comic.publisher.id.value, comic.publisher.name),
        series = with(comic.series) { SeriesDto(id.value, name, sortName, volume, yearBegan) },
        number = comic.number.raw,
        title = comic.title,
        coverDate = comic.coverDate?.toString(),
        storeDate = comic.storeDate?.toString(),
        summary = comic.summary,
        coverA = asCoverDto(comic.coverA),
        variantCovers = comic.variantCovers.map(::asCoverDto),
        credits = comic.credits.map { credit ->
            CreditDto(CreatorRefDto(credit.creator.id.value, credit.creator.name), credit.roles.map { it.name })
        },
        storyArcs = comic.storyArcs.map { StoryArcRefDto(it.id.value, it.name) },
        upc = comic.upc,
    )

    fun asComic(dto: ComicDto): Comic = Comic(
        id = ComicId(dto.id),
        publisher = Publisher(PublisherId(dto.publisher.id), dto.publisher.name),
        series = with(dto.series) { Series(SeriesId(id), name, sortName, volume, yearBegan) },
        number = IssueNumber(dto.number),
        title = dto.title,
        coverDate = dto.coverDate?.let(CalendarDate::parse),
        storeDate = dto.storeDate?.let(CalendarDate::parse),
        summary = dto.summary,
        coverA = asCover(dto.coverA),
        variantCovers = dto.variantCovers.map(::asCover),
        credits = dto.credits.map { credit ->
            Credit(
                creator = CreatorRef(CreatorId(credit.creator.id), credit.creator.name),
                roles = credit.roles.mapNotNull { role -> CreatorRole.entries.firstOrNull { it.name == role } }.toSet(),
            )
        },
        storyArcs = dto.storyArcs.map { StoryArcRef(StoryArcId(it.id), it.name) },
        upc = dto.upc,
    )

    fun asContainerDto(container: Container): ContainerDto = ContainerDto(
        id = container.id.value,
        name = container.name,
        kind = container.kind.name,
        entryCount = container.entryCount,
        createdAtEpochMillis = container.createdAtEpochMillis,
        labelLogo = container.label?.logoSlug?.name,
        labelText = container.label?.text?.takeIf { it.isNotEmpty() },
        labelTextPosition = container.label?.textPosition?.name,
        labelShowInQr = container.label?.showInQr ?: true,
        sortOrder = container.sortOrder,
    )

    fun asContainer(dto: ContainerDto): Container? {
        val kind = ContainerKind.entries.firstOrNull { it.name == dto.kind } ?: return null
        val logo = dto.labelLogo?.let { slug -> ContainerLogoSlug.entries.firstOrNull { it.name == slug } }
        val label = logo?.let {
            ContainerLabel(
                logoSlug = it,
                text = dto.labelText ?: "",
                textPosition = dto.labelTextPosition?.let { pos ->
                    LabelTextPosition.entries.firstOrNull { e -> e.name == pos }
                } ?: LabelTextPosition.NONE,
                showInQr = dto.labelShowInQr,
            )
        }
        return Container(
            id = ContainerId(dto.id),
            name = dto.name,
            kind = kind,
            entryCount = dto.entryCount,
            createdAtEpochMillis = dto.createdAtEpochMillis,
            label = label,
            sortOrder = dto.sortOrder,
        )
    }

    fun asEntryDto(entry: CollectionEntry): CollectionEntryDto = CollectionEntryDto(
        id = entry.id.value,
        scannedCode = entry.scannedCode,
        status = entry.state.name,
        comic = entry.comic?.let(::asComicDto),
        ownedCoverName = entry.ownedCoverName,
        addedAtEpochMillis = entry.addedAtEpochMillis,
        copyCount = entry.copyCount,
        containerId = entry.containerId?.value,
        containerName = entry.containerName,
    )

    fun asEntry(dto: CollectionEntryDto): CollectionEntry? {
        // "RESOLVED" and "NOT_FOUND" are legacy values from before FEAT-19 that may still be in
        // on-device caches. Map them forward to their EntryState equivalents.
        val state = when (dto.status) {
            "PENDING" -> EntryState.PENDING
            "RESOLVED", "IN_STACK" -> EntryState.IN_STACK
            "NOT_FOUND", "LOOKUP_FAILED" -> EntryState.LOOKUP_FAILED
            "IN_BOX" -> EntryState.IN_BOX
            "DELETED" -> EntryState.DELETED
            else -> return null
        }
        return CollectionEntry(
            id = EntryId(dto.id),
            scannedCode = dto.scannedCode,
            state = state,
            comic = dto.comic?.let(::asComic),
            ownedCoverName = dto.ownedCoverName,
            addedAtEpochMillis = dto.addedAtEpochMillis,
            copyCount = dto.copyCount,
            containerId = dto.containerId?.let(::ContainerId),
            containerName = dto.containerName,
        )
    }

    fun asCreatorDto(creator: Creator) = CreatorDto(
        creator.id.value, creator.name, creator.bio, creator.imageUrl,
        creator.birth?.toString(), creator.death?.toString(),
    )

    fun asCreator(dto: CreatorDto) = Creator(
        CreatorId(dto.id), dto.name, dto.bio, dto.imageUrl,
        dto.birth?.let(CalendarDate::parse), dto.death?.let(CalendarDate::parse),
    )

    fun asStoryArcDto(arc: StoryArc) = StoryArcDto(arc.id.value, arc.name, arc.description, arc.imageUrl)

    fun asStoryArc(dto: StoryArcDto) = StoryArc(StoryArcId(dto.id), dto.name, dto.description, dto.imageUrl)

    private fun asCoverDto(cover: Cover) = CoverDto(cover.name, cover.imageUrl, cover.upc)

    private fun asCover(dto: CoverDto) = Cover(dto.name, dto.imageUrl, dto.upc)
}
