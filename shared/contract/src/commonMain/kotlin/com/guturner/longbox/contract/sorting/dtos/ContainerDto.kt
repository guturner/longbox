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
    val sortOrder: Int = 0
)

@Serializable
data class ContainerListResponse(
    val containers: List<ContainerDto>
)

@Serializable
data class CreateContainerRequest(
    val name: String,
    val kind: String,
    val clientMutationId: String? = null
)

@Serializable
data class RenameContainerRequest(
    val name: String
)

@Serializable
data class MoveComicBookCollectionEntryToContainerRequest(
    val entryId: String
)

@Serializable
data class ReorderContainersRequest(
    val containerIds: List<String>
)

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
    val onlyIfUnarranged: Boolean = false
)

/** Clears label when logo is null. */
@Serializable
data class UpdateContainerLabelRequest(
    val logo: String? = null,
    val text: String? = null,
    val textPosition: String? = null,
    val showInQr: Boolean = true
)
