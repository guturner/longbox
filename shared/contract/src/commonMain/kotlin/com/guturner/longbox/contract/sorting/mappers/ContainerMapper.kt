package com.guturner.longbox.contract.sorting.mappers

import com.guturner.longbox.contract.sorting.dtos.ComicBookDividerDto
import com.guturner.longbox.contract.sorting.dtos.ContainerDto
import com.guturner.longbox.contract.sorting.dtos.EntrySortLevelDto
import com.guturner.longbox.contract.sorting.dtos.SaveComicBookDividerRequest
import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.labeling.constants.ContainerLabelLogo
import com.guturner.longbox.domain.labeling.constants.ContainerLabelTextPosition
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSortField
import com.guturner.longbox.domain.sorting.constants.ComicBookDividerColor
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortLevel
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.ComicBookDivider
import com.guturner.longbox.domain.sorting.entities.ComicBookDividerDraft
import com.guturner.longbox.domain.sorting.entities.Container

object ContainerMapper {
    fun asContainerDto(container: Container): ContainerDto = ContainerDto(
        id = container.id.value,
        name = container.name,
        kind = container.kind.name,
        entryCount = container.entryCount,
        createdAtEpochMillis = container.createdAtEpochMillis,
        labelLogo = container.label?.logo?.name,
        labelText = container.label?.text?.takeIf { it.isNotEmpty() },
        labelTextPosition = container.label?.textPosition?.name,
        labelShowInQr = container.label?.showInQr ?: true,
        sortOrder = container.sortOrder,
        entrySort = asEntrySortDtos(container.entrySort),
        autoNamed = container.isAutoNamed,
        dividers = container.dividers.map(::asComicBookDividerDto),
    )

    fun asComicBookDividerDto(divider: ComicBookDivider): ComicBookDividerDto =
        ComicBookDividerDto(divider.id.value, divider.title, divider.color.name, divider.position)

    /** A colour a newer version added shows as black rather than failing. */
    fun asComicBookDivider(dto: ComicBookDividerDto): ComicBookDivider =
        ComicBookDivider(ComicBookDividerId(dto.id), dto.title, asDividerColor(dto.color) ?: ComicBookDividerColor.BLACK, dto.position)

    fun asSaveComicBookDividerRequest(
        draft: ComicBookDividerDraft,
        position: Int = 0,
    ): SaveComicBookDividerRequest = SaveComicBookDividerRequest(draft.title, draft.color.name, position)

    /** Null when [SaveComicBookDividerRequest.color] names no colour, so the server can refuse it. */
    fun asComicBookDividerDraft(request: SaveComicBookDividerRequest): ComicBookDividerDraft? =
        asDividerColor(request.color)?.let { ComicBookDividerDraft(request.title, it) }

    private fun asDividerColor(name: String): ComicBookDividerColor? = ComicBookDividerColor.entries.firstOrNull { it.name == name }

    fun asEntrySortDtos(sort: ComicBookCollectionSortSpec): List<EntrySortLevelDto> = sort.levels.map { EntrySortLevelDto(it.field.name, it.ascending) }

    /** Levels on fields this version doesn't know (from a newer one) are left out. */
    fun asEntrySort(levels: List<EntrySortLevelDto>): ComicBookCollectionSortSpec = ComicBookCollectionSortSpec(
        levels.mapNotNull { level ->
            ComicBookCollectionSortField.entries.firstOrNull { it.name == level.field }?.let { ComicBookCollectionSortLevel(it, level.ascending) }
        },
    )

    fun asContainer(dto: ContainerDto): Container? {
        val kind = ContainerKind.entries.firstOrNull { it.name == dto.kind } ?: return null

        val logo = dto.labelLogo?.let { slug -> ContainerLabelLogo.entries.firstOrNull { it.name == slug } }

        val label = logo?.let {
            ContainerLabel(
                logo = it,
                text = dto.labelText ?: "",
                textPosition = dto.labelTextPosition?.let { pos ->
                    ContainerLabelTextPosition.entries.firstOrNull { e -> e.name == pos }
                } ?: ContainerLabelTextPosition.NONE,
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
            entrySort = asEntrySort(dto.entrySort),
            isAutoNamed = dto.autoNamed,
            dividers = dto.dividers.map(::asComicBookDivider),
        )
    }
}
