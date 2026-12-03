package com.guturner.longbox.contract.sorting.mappers

import com.guturner.longbox.contract.sorting.dtos.ContainerDto
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.labeling.constants.ContainerLabelLogo
import com.guturner.longbox.domain.labeling.constants.ContainerLabelTextPosition
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ContainerKind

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
        )
    }
}
