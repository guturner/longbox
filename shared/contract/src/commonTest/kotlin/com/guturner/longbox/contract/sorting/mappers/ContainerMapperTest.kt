package com.guturner.longbox.contract.sorting.mappers

import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.labeling.constants.ContainerLabelLogo
import com.guturner.longbox.domain.labeling.constants.ContainerLabelTextPosition
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.Container
import kotlin.test.Test
import kotlin.test.assertEquals

class ContainerMapperTest {
    @Test
    fun testAsContainerDto() {
        // Given
        val container = Container(
            id = ContainerId("100"),
            name = "Shortbox 1",
            kind = ContainerKind.SHORT_BOX,
            entryCount = 1,
            createdAtEpochMillis = 1L,
            label = ContainerLabel(
                logo = ContainerLabelLogo.BATMAN,
                text = "BATMAN",
                textPosition = ContainerLabelTextPosition.ABOVE,
                showInQr = true,
            ),
            sortOrder = 0,
        )

        // When
        val containerDto = ContainerMapper.asContainerDto(container)

        // Then
        assertEquals("100", containerDto.id)
        assertEquals("Shortbox 1", containerDto.name)
        assertEquals("SHORT_BOX", containerDto.kind)
        assertEquals(1, containerDto.entryCount)
        assertEquals("BATMAN", containerDto.labelLogo)
        assertEquals("BATMAN", containerDto.labelText)
        assertEquals("ABOVE", containerDto.labelTextPosition)
        assertEquals(true, containerDto.labelShowInQr)
        assertEquals(0, containerDto.sortOrder)
    }
}
