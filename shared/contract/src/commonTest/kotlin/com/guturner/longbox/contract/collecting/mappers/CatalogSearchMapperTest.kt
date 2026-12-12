package com.guturner.longbox.contract.collecting.mappers

import com.guturner.longbox.contract.collecting.dtos.ComicBookSeriesSummaryDto
import com.guturner.longbox.contract.collecting.dtos.SeriesSearchResponse
import com.guturner.longbox.contract.crediting.dtos.ComicBookPublisherDto
import com.guturner.longbox.contract.sorting.dtos.StoryArcDto
import com.guturner.longbox.contract.sorting.dtos.StoryArcRefDto
import com.guturner.longbox.contract.sorting.mappers.StoryArcMapper
import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class CatalogSearchMapperTest {

    private val image = ComicBookPublisher(PublisherId(7), "Image")
    private val saga = ComicBookSeriesSummary(ComicBookSeriesId(500), "Saga (2012)", image, yearBegan = 2012, issueCount = 72)

    @Test
    fun testPublisherRoundTrips() {
        // When
        val dto = CatalogSearchMapper.asComicBookPublisherDto(image)

        // Then
        assertEquals(ComicBookPublisherDto(7, "Image"), dto)
        assertEquals(image, CatalogSearchMapper.asComicBookPublisher(dto))
    }

    @Test
    fun testSeriesSummaryRoundTrips() {
        // When
        val dto = CatalogSearchMapper.asComicBookSeriesSummaryDto(saga)

        // Then
        assertEquals(ComicBookSeriesSummaryDto(500, "Saga (2012)", ComicBookPublisherDto(7, "Image"), 2012, 72), dto)
        assertEquals(saga, CatalogSearchMapper.asComicBookSeriesSummary(dto))
    }

    @Test
    fun testSeriesSummaryWithoutOptionalFieldsDecodes() {
        // Given
        val json = """{"series":[{"id":500,"displayName":"Saga (2012)","publisher":{"id":7,"name":"Image"}}]}"""

        // When
        val response = Json.decodeFromString(SeriesSearchResponse.serializer(), json)

        // Then
        val summary = CatalogSearchMapper.asComicBookSeriesSummary(response.series.single())
        assertEquals(ComicBookSeriesSummary(ComicBookSeriesId(500), "Saga (2012)", image), summary)
    }

    @Test
    fun testStoryArcRoundTrips() {
        // Given
        val arc = StoryArcRef(StoryArcId(42), "Knightfall")

        // When
        val dto = CatalogSearchMapper.asStoryArcRefDto(arc)

        // Then
        assertEquals(StoryArcRefDto(42, "Knightfall"), dto)
        assertEquals(arc, CatalogSearchMapper.asStoryArcRef(dto))
    }

    @Test
    fun testStoryArcRefsKeepTheirCatalog() {
        // Given (FEAT-45)
        val comicVine = StoryArcRef(StoryArcId(61292, IntegrationId.COMICVINE), "DC K.O.")
        val metron = StoryArcRef(StoryArcId(2071), "DC K.O.")

        // When / Then: Metron's are written as they were before FEAT-45
        assertEquals(StoryArcRefDto(61292, "DC K.O.", "comicvine"), CatalogSearchMapper.asStoryArcRefDto(comicVine))
        assertEquals(StoryArcRefDto(2071, "DC K.O."), CatalogSearchMapper.asStoryArcRefDto(metron))
        assertEquals(comicVine, CatalogSearchMapper.asStoryArcRef(StoryArcRefDto(61292, "DC K.O.", "comicvine")))
        assertEquals(metron, CatalogSearchMapper.asStoryArcRef(StoryArcRefDto(2071, "DC K.O.")))
    }

    @Test
    fun testStoryArcsKeepTheirCatalog() {
        // Given
        val arc = StoryArc(StoryArcId(61292, IntegrationId.COMICVINE), "DC K.O.", "A tournament.", null)

        // When
        val dto = StoryArcMapper.asStoryArcDto(arc)

        // Then
        assertEquals(StoryArcDto(61292, "DC K.O.", "A tournament.", null, "comicvine"), dto)
        assertEquals(arc, StoryArcMapper.asStoryArc(dto))
    }
}
