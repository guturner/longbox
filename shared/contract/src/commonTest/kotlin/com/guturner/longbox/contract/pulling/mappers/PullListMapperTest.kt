package com.guturner.longbox.contract.pulling.mappers

import com.guturner.longbox.contract.pulling.dtos.PullListChangeDto
import com.guturner.longbox.contract.pulling.dtos.PullListChangesRequest
import com.guturner.longbox.contract.pulling.dtos.PullListEntryDto
import com.guturner.longbox.contract.pulling.dtos.PullListMarkDto
import com.guturner.longbox.contract.pulling.dtos.PullListMarkKind
import com.guturner.longbox.contract.pulling.dtos.PullListResponse
import com.guturner.longbox.contract.pulling.dtos.SeriesExclusionDto
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.SeriesExclusion
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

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
}
