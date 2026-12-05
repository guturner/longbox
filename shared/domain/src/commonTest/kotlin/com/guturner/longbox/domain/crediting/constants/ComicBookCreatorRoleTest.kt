package com.guturner.longbox.domain.crediting.constants

import kotlin.test.Test
import kotlin.test.assertEquals

class ComicBookCreatorRoleTest {

    @Test
    fun testCatalogRoleNamesMapToRoles() {
        // Given: every spelling the catalog uses for each role
        val expected = mapOf(
            ComicBookCreatorRole.WRITER to listOf("writer", "script", "plot", "story"),
            ComicBookCreatorRole.ARTIST to listOf("artist"),
            ComicBookCreatorRole.PENCILLER to listOf("penciller", "pencils"),
            ComicBookCreatorRole.INKER to listOf("inker", "inks"),
            ComicBookCreatorRole.COLORIST to listOf("colorist", "colors", "colourist"),
            ComicBookCreatorRole.LETTERER to listOf("letterer", "letters"),
            ComicBookCreatorRole.COVER_ARTIST to listOf("cover", "cover artist"),
            ComicBookCreatorRole.EDITOR to listOf("editor", "assistant editor", "group editor", "editor in chief"),
        )

        // When / Then
        for ((role, names) in expected) {
            for (name in names) assertEquals(role, ComicBookCreatorRole.fromCatalogName(name), "\"$name\"")
        }
    }

    @Test
    fun testCatalogNamesIgnoreCaseAndSurroundingSpace() {
        // When / Then
        assertEquals(ComicBookCreatorRole.WRITER, ComicBookCreatorRole.fromCatalogName("  Writer "))
        assertEquals(ComicBookCreatorRole.COVER_ARTIST, ComicBookCreatorRole.fromCatalogName("Cover Artist"))
    }

    @Test
    fun testUnknownCatalogNameIsOther() {
        // When / Then: still credited, just not filterable as writer or artist
        assertEquals(ComicBookCreatorRole.OTHER, ComicBookCreatorRole.fromCatalogName("Production"))
        assertEquals(ComicBookCreatorRole.OTHER, ComicBookCreatorRole.fromCatalogName(""))
    }

    @Test
    fun testOnlyPencilsInksAndArtistCountAsInteriorArt() {
        // When
        val interior = ComicBookCreatorRole.entries.filter { it.isInteriorArt }.toSet()

        // Then: "filter by artist" matches the people who drew the pages, not cover artists or colorists
        assertEquals(setOf(ComicBookCreatorRole.ARTIST, ComicBookCreatorRole.PENCILLER, ComicBookCreatorRole.INKER), interior)
    }
}
