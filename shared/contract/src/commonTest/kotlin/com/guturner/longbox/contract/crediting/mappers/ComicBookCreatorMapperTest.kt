package com.guturner.longbox.contract.crediting.mappers

import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.crediting.entities.ComicBookCreator
import kotlin.test.Test
import kotlin.test.assertEquals

class ComicBookCreatorMapperTest {

    @Test
    fun testDatesTheCatalogHasOrHasntSurviveTheTrip() {
        // Given
        val lee = ComicBookCreator(ComicBookCreatorId(1), "Stan Lee", "Excelsior!", null, CalendarDate(1922, 12, 28), CalendarDate(2018, 11, 12))
        val snyder = ComicBookCreator(ComicBookCreatorId(2), "Scott Snyder", null, null, null, null)

        // When / Then
        listOf(lee, snyder).forEach { creator ->
            assertEquals(creator, ComicBookCreatorMapper.asComicBookCreator(ComicBookCreatorMapper.asComicBookCreatorDto(creator)))
        }
    }
}
