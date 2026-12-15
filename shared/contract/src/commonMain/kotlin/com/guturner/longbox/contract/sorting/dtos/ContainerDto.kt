package com.guturner.longbox.contract.sorting.dtos

import kotlinx.serialization.Serializable

@Serializable
data class ContainerDto(
    val id: String,
    val name: String,
    val kind: String,
    val entryCount: Int,
    val createdAtEpochMillis: Long,
    val labelLogo: String? = null,
    val labelText: String? = null,
    val labelTextPosition: String? = null,
    val labelShowInQr: Boolean = true,
    /** 1-based shelf slot (slot index + 1). Gaps are empty slots, so values needn't be contiguous. */
    val sortOrder: Int = 0,
    /** How the container's comics are ordered; empty for the default order. */
    val entrySort: List<EntrySortLevelDto> = emptyList(),
    /** [name] was worked out from the titles inside rather than typed (FEAT-37). */
    val autoNamed: Boolean = false,
    /** The dividers between its comics (FEAT-47); only boxes have them. */
    val dividers: List<ComicBookDividerDto> = emptyList(),
)

/**
 * A divider in a box (FEAT-47). [color] is a ComicBookDividerColor name; [position] is its place among everything in
 * the box, dividers included, counting from 0.
 */
@Serializable
data class ComicBookDividerDto(
    val id: String,
    val title: String = "",
    val color: String,
    val position: Int,
)

/** `POST /api/v1/containers/{id}/dividers` puts a divider in a box at [position]; `PUT …/dividers/{dividerId}` changes one (position ignored). */
@Serializable
data class SaveComicBookDividerRequest(
    val title: String = "",
    val color: String,
    val position: Int = 0,
)

/** `PUT /api/v1/containers/{id}/dividers/{dividerId}/position`: moves a divider to [position]. */
@Serializable
data class MoveComicBookDividerRequest(val position: Int)

/** One level of a container's comic order: [field] is a ComicBookCollectionSortField name. */
@Serializable
data class EntrySortLevelDto(
    val field: String,
    val ascending: Boolean = true,
)

/** Saves how a container's comics are ordered; no levels goes back to the default order. */
@Serializable
data class UpdateContainerEntrySortRequest(val levels: List<EntrySortLevelDto> = emptyList())

/**
 * The account's containers, and the order the whole library shows in (FIX-99). [librarySort] is missing from a
 * server older than that, and from the answer to saving a shelf layout; a device keeps the order it has then.
 */
@Serializable
data class ContainerListResponse(
    val containers: List<ContainerDto>,
    val librarySort: LibrarySortDto? = null,
)

/** `PUT /api/v1/containers/library-sort`: how the whole library is ordered (FIX-99); no levels is the default order. */
@Serializable
data class LibrarySortDto(val levels: List<EntrySortLevelDto> = emptyList())

/** A blank [name] leaves the container to name itself from the titles inside (FEAT-37). */
@Serializable
data class CreateContainerRequest(
    val name: String,
    val kind: String,
    val clientMutationId: String? = null,
)

/** A blank [name] goes back to naming the container from the titles inside (FEAT-37). */
@Serializable
data class RenameContainerRequest(val name: String)

@Serializable
data class MoveComicBookCollectionEntryToContainerRequest(val entryId: String)

@Serializable
data class ReorderContainersRequest(val containerIds: List<String>)

/**
 * Saves the shelf layout for the account, so every device shows the same shelves.
 *
 * [slots] is read left to right, row by row: index `i` is slot `i`, null is an empty slot.
 * Unknown ids are treated as empty; containers left out keep their slot if it's still free.
 * With [onlyIfUnarranged], the layout is only saved if the account's shelves are still in
 * creation order — used once per device to carry over a layout saved before layouts synced.
 */
@Serializable
data class UpdateContainerLayoutRequest(
    val slots: List<String?>,
    val onlyIfUnarranged: Boolean = false,
)

/** Clears label when logo is null. */
@Serializable
data class UpdateContainerLabelRequest(
    val logo: String? = null,
    val text: String? = null,
    val textPosition: String? = null,
    val showInQr: Boolean = true,
)
