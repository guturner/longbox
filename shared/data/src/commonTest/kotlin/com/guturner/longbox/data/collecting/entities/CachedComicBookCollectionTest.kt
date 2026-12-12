package com.guturner.longbox.data.collecting.entities

import com.guturner.longbox.contract.sorting.dtos.StoryArcDto
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class CachedComicBookCollectionTest {

    @Test
    fun testArcKeysSeparateCatalogs() {
        // Then: Metron's keep the bare number they had before FEAT-45
        assertEquals("2071", storyArcKey(2071, null))
        assertEquals("comicvine:2071", storyArcKey(2071, "comicvine"))
    }

    @Test
    fun testACacheSavedBeforeFeat45StillReads() {
        // Given: arcs keyed by number, as older apps saved them
        val saved = """{"entries":[],"syncedAtEpochMillis":0,"arcs":{"2071":{"id":2071,"name":"DC K.O."}}}"""

        // When
        val cache = Json.decodeFromString(CachedComicBookCollection.serializer(), saved)

        // Then
        assertEquals(StoryArcDto(2071, "DC K.O."), cache.storyArcs[storyArcKey(2071, null)])
    }
}
