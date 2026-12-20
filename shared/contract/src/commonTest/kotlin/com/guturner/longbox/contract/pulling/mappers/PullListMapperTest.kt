package com.guturner.longbox.contract.pulling.mappers

import com.guturner.longbox.contract.pulling.dtos.PullListChangeDto
import com.guturner.longbox.contract.pulling.dtos.PullListChangesRequest
import com.guturner.longbox.contract.pulling.dtos.PullListEntryDto
import com.guturner.longbox.contract.pulling.dtos.PullListMarkDto
import com.guturner.longbox.contract.pulling.dtos.PullListMarkKind
import com.guturner.longbox.contract.pulling.dtos.PullListResponse
import com.guturner.longbox.contract.pulling.dtos.SeriesExclusionDto
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.pulling.entities.PullList
import com.guturner.longbox.domain.pulling.entities.PullListChange
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.PullListMark
import com.guturner.longbox.domain.pulling.entities.SeriesExclusion
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import com.guturner.longbox.domain.pulling.constants.PullListMarkKind as DomainMarkKind

class PullListMapperTest {

    private val dcWithoutBatman = PullListEntry.ByPublisher("DC Comics", listOf(SeriesExclusion(ComicBookSeriesId(10), "Batman (2016)")))
    private val sagaRun = PullListEntry.BySeries(ComicBookSeriesId(500), "Saga (2012)", "Image", fromIssue = "55", toIssue = "66")

    @Test
    fun testPublisherRoundTrips() {
        // When
        val dto = PullListMapper.asPullListEntryDto(dcWithoutBatman)

        // Then
        assertEquals(PullListEntryDto.Publisher("DC Comics", listOf(SeriesExclusionDto(10, "Batman (2016)"))), dto)
        assertEquals<PullListEntry>(dcWithoutBatman, PullListMapper.asPullListEntry(dto))
    }

    @Test
    fun testSeriesRoundTrips() {
        // When
        val dto = PullListMapper.asPullListEntryDto(sagaRun)

        // Then
        assertEquals(PullListEntryDto.Series(500, "Saga (2012)", "Image", "55", "66"), dto)
        assertEquals<PullListEntry>(sagaRun, PullListMapper.asPullListEntry(dto))
    }

    @Test
    fun testKeyMatchesTheDomainKey() {
        // Then
        assertEquals("publisher:DC Comics", PullListMapper.keyOf(PullListEntryDto.Publisher("DC Comics")))
        assertEquals("series:500:55:66", PullListMapper.keyOf(PullListMapper.asPullListEntryDto(sagaRun)))
    }

    @Test
    fun testChangesRoundTripThroughJson() {
        // Given
        val request = PullListChangesRequest(
            listOf(
                PullListChangeDto.AddEntry(PullListMapper.asPullListEntryDto(sagaRun)),
                PullListChangeDto.RemoveEntry(PullListEntryDto.Publisher("Marvel")),
                PullListChangeDto.Mark(PullListMarkDto("2024-10-02", 7, PullListMarkKind.SKIPPED), marked = true),
            ),
        )

        // When
        val json = Json.encodeToString(PullListChangesRequest.serializer(), request)

        // Then
        assertEquals(request, Json.decodeFromString(PullListChangesRequest.serializer(), json))
    }

    @Test
    fun testEmptyResponseDecodes() {
        // Then
        assertEquals(PullListResponse(), Json.decodeFromString(PullListResponse.serializer(), "{}"))
    }

    @Test
    fun testPullListsRoundTrip() {
        // Given
        val pullList = PullList(listOf(dcWithoutBatman, sagaRun), listOf(PullListMark(CalendarDate(2024, 10, 2), ComicBookId(7), DomainMarkKind.SKIPPED)))

        // When
        val dto = PullListMapper.asPullListResponse(pullList)

        // Then
        assertEquals(listOf(PullListMarkDto("2024-10-02", 7, PullListMarkKind.SKIPPED)), dto.marks)
        assertEquals(pullList, PullListMapper.asPullList(dto))
    }

    @Test
    fun testChangesRoundTrip() {
        // Given
        val changes = listOf(
            PullListChange.AddEntry(sagaRun),
            PullListChange.RemoveEntry(dcWithoutBatman),
            PullListChange.Mark(PullListMark(CalendarDate(2024, 10, 2), ComicBookId(7), DomainMarkKind.PICKED_UP), marked = false),
        )

        // Then
        assertEquals(changes, changes.map { PullListMapper.asPullListChange(PullListMapper.asPullListChangeDto(it)) })
    }

    @Test
    fun testAMarkWhoseWeekIsntADateDoesNotMap() {
        // Given
        val mark = PullListMarkDto("next week", 7, PullListMarkKind.PICKED_UP)

        // Then
        assertNull(PullListMapper.asPullListChange(PullListChangeDto.Mark(mark, marked = true)))
        assertNull(PullListMapper.asPullList(PullListResponse(marks = listOf(mark))))
    }
}
