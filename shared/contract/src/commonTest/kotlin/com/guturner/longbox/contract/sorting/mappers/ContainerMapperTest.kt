package com.guturner.longbox.contract.sorting.mappers

import com.guturner.longbox.contract.sorting.dtos.ContainerDto
import com.guturner.longbox.contract.sorting.dtos.EntrySortLevelDto
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.labeling.constants.ContainerLabelLogo
import com.guturner.longbox.domain.labeling.constants.ContainerLabelTextPosition
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSortField
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortLevel
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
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

    @Test
    fun testEntrySortRoundTrips() {
        // Given
        val sort = ComicBookCollectionSortSpec(
            listOf(
                ComicBookCollectionSortLevel(ComicBookCollectionSortField.TITLE),
                ComicBookCollectionSortLevel(ComicBookCollectionSortField.ISSUE_NUMBER, false),
            ),
        )
        val container = Container(ContainerId("c"), "Long Box 1", ContainerKind.LONG_BOX, entryCount = 0, createdAtEpochMillis = 0, entrySort = sort)

        // When
        val dto = ContainerMapper.asContainerDto(container)

        // Then
        assertEquals(listOf(EntrySortLevelDto("TITLE", true), EntrySortLevelDto("ISSUE_NUMBER", false)), dto.entrySort)
        assertEquals(sort, ContainerMapper.asContainer(dto)?.entrySort)
    }

    @Test
    fun testAutoNamedRoundTrips() {
        // Given: named from its titles (FEAT-37)
        val container = Container(ContainerId("c"), "BATMA-SUISQ", ContainerKind.SHORT_BOX, entryCount = 0, createdAtEpochMillis = 0, isAutoNamed = true)

        // When
        val dto = ContainerMapper.asContainerDto(container)

        // Then
        assertEquals(true, dto.autoNamed)
        assertEquals(container, ContainerMapper.asContainer(dto))
        assertEquals(false, ContainerMapper.asContainer(dto.copy(autoNamed = false))?.isAutoNamed)
    }

    @Test
    fun testEntrySortLeavesOutFieldsThisVersionDoesNotKnow() {
        // When: saved by a newer version
        val sort = ContainerMapper.asEntrySort(listOf(EntrySortLevelDto("SHOE_SIZE"), EntrySortLevelDto("TITLE")))

        // Then
        assertEquals(ComicBookCollectionSortSpec(listOf(ComicBookCollectionSortLevel(ComicBookCollectionSortField.TITLE))), sort)
    }

    @Test
    fun testAContainerWithNoEntrySortHasTheDefaultOrder() {
        // When
        val container = ContainerMapper.asContainer(ContainerDto("c", "Long Box 1", "LONG_BOX", entryCount = 0, createdAtEpochMillis = 0))

        // Then
        assertEquals(ComicBookCollectionSortSpec(), container?.entrySort)
    }
}
