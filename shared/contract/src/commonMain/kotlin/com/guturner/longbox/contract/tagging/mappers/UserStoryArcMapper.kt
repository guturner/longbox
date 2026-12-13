package com.guturner.longbox.contract.tagging.mappers

import com.guturner.longbox.contract.tagging.dtos.SaveUserStoryArcRequest
import com.guturner.longbox.contract.tagging.dtos.UserStoryArcDto
import com.guturner.longbox.contract.tagging.dtos.UserStoryArcRefDto
import com.guturner.longbox.contract.tagging.dtos.UserStoryArcSortDto
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.constants.UserStoryArcColor
import com.guturner.longbox.domain.tagging.constants.UserStoryArcSortField
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.domain.tagging.entities.UserStoryArcRef
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort

object UserStoryArcMapper {
    fun asUserStoryArcDto(arc: UserStoryArc) = UserStoryArcDto(
        id = arc.id.value,
        name = arc.name,
        description = arc.description,
        imageUrl = arc.imageUrl,
        color = arc.color?.name,
        catalogId = arc.catalogId?.value,
        catalogSource = arc.catalogId?.sourceName,
        alias = arc.alias,
    )

    fun asUserStoryArc(dto: UserStoryArcDto) = UserStoryArc(
        id = UserStoryArcId(dto.id),
        name = dto.name,
        description = dto.description,
        imageUrl = dto.imageUrl,
        color = asColor(dto.color),
        catalogId = dto.catalogId?.let { StoryArcId.of(it, dto.catalogSource) },
        alias = dto.alias,
    )

    fun asUserStoryArcRefDto(ref: UserStoryArcRef) =
        UserStoryArcRefDto(ref.id.value, ref.name, ref.color?.name, ref.catalogId?.value, ref.catalogId?.sourceName)

    fun asUserStoryArcRef(dto: UserStoryArcRefDto) =
        UserStoryArcRef(UserStoryArcId(dto.id), dto.name, asColor(dto.color), dto.catalogId?.let { StoryArcId.of(it, dto.catalogSource) })

    fun asSaveUserStoryArcRequest(draft: UserStoryArcDraft) = SaveUserStoryArcRequest(
        name = draft.name,
        description = draft.description,
        imageUrl = draft.imageUrl,
        color = draft.color?.name,
        catalogId = draft.catalogId?.value,
        catalogSource = draft.catalogId?.sourceName,
        alias = draft.alias,
    )

    /** Null when [SaveUserStoryArcRequest.color] names no colour, so the server can refuse it. */
    fun asUserStoryArcDraft(request: SaveUserStoryArcRequest): UserStoryArcDraft? {
        val color = request.color?.let { asColor(it) ?: return null }
        val catalogId = request.catalogId?.let { StoryArcId.of(it, request.catalogSource) }
        return UserStoryArcDraft(request.name, request.description, request.imageUrl, color, catalogId, request.alias)
    }

    fun asUserStoryArcSortDto(sort: UserStoryArcSort) = UserStoryArcSortDto(sort.field.name, sort.ascending)

    /** Null when [UserStoryArcSortDto.field] names no field, as from a newer app version; the server refuses it, a device uses the default. */
    fun asUserStoryArcSort(dto: UserStoryArcSortDto): UserStoryArcSort? =
        UserStoryArcSortField.entries.firstOrNull { it.name == dto.field }?.let { UserStoryArcSort(it, dto.ascending) }

    /** A colour a newer app version added shows as no colour rather than failing. */
    private fun asColor(name: String?): UserStoryArcColor? = UserStoryArcColor.entries.firstOrNull { it.name == name }
}
