package com.guturner.longbox.contract.sorting.mappers

import com.guturner.longbox.contract.sorting.dtos.ComicBookDividerDto
import com.guturner.longbox.contract.sorting.dtos.ContainerDto
import com.guturner.longbox.contract.sorting.dtos.ContainerListResponse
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
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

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

    @Test
    fun testDividersTravelWithTheirBox() {
        // Given (FEAT-47)
        val divider = ComicBookDivider(ComicBookDividerId("d1"), "DC COMICS", ComicBookDividerColor.BLUE, 3)
        val box = Container(ContainerId("100"), "Event Box", ContainerKind.SHORT_BOX, 12, createdAtEpochMillis = 1L, dividers = listOf(divider))

        // When
        val dto = ContainerMapper.asContainerDto(box)

        // Then
        assertEquals(listOf(ComicBookDividerDto("d1", "DC COMICS", "BLUE", 3)), dto.dividers)
        assertEquals(box, ContainerMapper.asContainer(dto))
    }

    @Test
    fun testADividerColourFromANewerVersionShowsAsBlack() {
        // When
        val divider = ContainerMapper.asComicBookDivider(ComicBookDividerDto("d1", color = "TEAL", position = 0))

        // Then
        assertEquals(ComicBookDividerColor.BLACK, divider.color)
    }

    @Test
    fun testDividerRequestsBothWays() {
        // Given
        val draft = ComicBookDividerDraft("1.1 Owls", ComicBookDividerColor.PINK)

        // When
        val request = ContainerMapper.asSaveComicBookDividerRequest(draft, position = 7)

        // Then: an unknown colour can't be saved
        assertEquals(SaveComicBookDividerRequest("1.1 Owls", "PINK", 7), request)
        assertEquals(draft, ContainerMapper.asComicBookDividerDraft(request))
        assertNull(ContainerMapper.asComicBookDividerDraft(request.copy(color = "TEAL")))
    }

    @Test
    fun testAListFromAServerWithoutLibraryOrdersHasNone() {
        // When: FIX-99's servers add the library's order; older ones don't have it
        val list = Json.decodeFromString(ContainerListResponse.serializer(), """{"containers":[]}""")

        // Then: null, so a device keeps the order it has rather than clearing it
        assertNull(list.librarySort)
    }

    @Test
    fun testALabelSurvivesTheTripAndOneFromANewerServerLosesOnlyWhatIsntKnown() {
        // Given
        val label = ContainerLabel(ContainerLabelLogo.BATMAN, "Owls", ContainerLabelTextPosition.BELOW, showInQr = false)
        val box = Container(ContainerId("a"), "Box", ContainerKind.LONG_BOX, entryCount = 0, createdAtEpochMillis = 0, label = label)
        val dto = ContainerMapper.asContainerDto(box)

        // Then
        assertEquals(label, ContainerMapper.asContainer(dto)?.label)
        assertEquals(
            ContainerLabel(ContainerLabelLogo.BATMAN),
            ContainerMapper.asContainer(ContainerMapper.asContainerDto(box.copy(label = ContainerLabel(ContainerLabelLogo.BATMAN))))?.label,
        )

        // When
        val newer = ContainerMapper.asContainer(dto.copy(labelText = null, labelTextPosition = "DIAGONAL"))?.label

        // Then
        assertEquals("" to ContainerLabelTextPosition.NONE, newer?.text to newer?.textPosition)
    }
}
