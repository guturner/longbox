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

/** Clears label when logo is null. */
@Serializable
data class UpdateContainerLabelRequest(
    val logo: String? = null,
    val text: String? = null,
    val textPosition: String? = null,
    val showInQr: Boolean = true
)
