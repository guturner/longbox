package com.guturner.longbox.contract.collecting.mappers

import com.guturner.longbox.contract.collecting.dtos.CatalogLookupRequest
import com.guturner.longbox.contract.collecting.dtos.ComicBookAliasDto
import com.guturner.longbox.contract.collecting.dtos.ComicBookCollectionEntryDto
import com.guturner.longbox.contract.collecting.mappers.ComicBookMapper.asComicBook
import com.guturner.longbox.contract.collecting.mappers.ComicBookMapper.asComicBookDto
import com.guturner.longbox.contract.tagging.mappers.UserStoryArcMapper
import com.guturner.longbox.domain.collecting.constants.CatalogLookupAction
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookAlias
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ContainerId

object ComicBookCollectionEntryMapper {
    fun asComicBookCollectionEntryDto(entry: ComicBookCollectionEntry): ComicBookCollectionEntryDto = ComicBookCollectionEntryDto(
        id = entry.id.value,
        scannedBarcode = entry.scannedBarcode.orEmpty(),
        state = entry.state.name,
        comicBook = entry.comicBook?.let(::asComicBookDto),
        ownedCoverName = entry.ownedCoverName,
        addedAtEpochMillis = entry.addedAtEpochMillis,
        copyCount = entry.copyCount,
        containerId = entry.containerId?.value,
        containerName = entry.containerName,
        userStoryArcs = entry.userStoryArcs.map(UserStoryArcMapper::asUserStoryArcRefDto),
        linkedByHand = entry.isLinkedByHand,
        alias = entry.alias.takeUnless { it.isEmpty }?.let(::asComicBookAliasDto),
        lookupPaused = entry.isLookupPaused,
    )

    fun asComicBookCollectionEntry(dto: ComicBookCollectionEntryDto): ComicBookCollectionEntry? {
        val state = when (dto.state) {
            "LOOKUP_FAILED" -> ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED
            "PENDING" -> ComicBookCollectionEntryLifecycleState.PENDING
            "IN_BOX" -> ComicBookCollectionEntryLifecycleState.IN_BOX
            "IN_STACK" -> ComicBookCollectionEntryLifecycleState.IN_STACK
            "DELETED" -> ComicBookCollectionEntryLifecycleState.DELETED
            else -> return null
        }

        return ComicBookCollectionEntry(
            id = ComicBookCollectionEntryId(dto.id),
            scannedBarcode = dto.scannedBarcode.ifEmpty { null },
            state = state,
            comicBook = dto.comicBook?.let(::asComicBook),
            ownedCoverName = dto.ownedCoverName,
            addedAtEpochMillis = dto.addedAtEpochMillis,
            copyCount = dto.copyCount,
            containerId = dto.containerId?.let(::ContainerId),
            containerName = dto.containerName,
            userStoryArcs = dto.userStoryArcs.map(UserStoryArcMapper::asUserStoryArcRef),
            isLinkedByHand = dto.linkedByHand,
            alias = dto.alias?.let(::asComicBookAlias) ?: ComicBookAlias.NONE,
            isLookupPaused = dto.lookupPaused,
        )
    }

    /** Null for an action this version doesn't know. */
    fun asCatalogLookupAction(request: CatalogLookupRequest): CatalogLookupAction? = CatalogLookupAction.entries.firstOrNull { it.name == request.action }

    fun asCatalogLookupRequest(action: CatalogLookupAction) = CatalogLookupRequest(action.name)

    fun asComicBookAliasDto(alias: ComicBookAlias) = ComicBookAliasDto(alias.title, alias.issueNumber)

    fun asComicBookAlias(dto: ComicBookAliasDto) = ComicBookAlias(dto.title, dto.issueNumber)
}
