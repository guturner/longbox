package com.guturner.longbox.server.collecting.clients.metron.mappers

import com.guturner.longbox.domain.crediting.constants.ComicBookCreatorRole
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronCredit
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronGeneric
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronIssue
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronIssueSeries
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronVariant
import kotlin.test.Test
import kotlin.test.assertEquals

class MetronMapperTest {

    private val issue = MetronIssue(
        id = 140_000,
        publisher = MetronGeneric(2, "DC Comics"),
        series = MetronIssueSeries(9000, "Absolute Batman", "", 1, 2024),
        number = "1",
        name = listOf("The Zoo, Part One"),
        storeDate = "2024-10-09",
        coverDate = "2024-12-01",
        upc = "76194138548000111",
        desc = "A new Batman.",
        image = "https://static.metron.cloud/media/issue/a.jpg",
        arcs = listOf(MetronGeneric(77, "The Zoo")),
        credits = listOf(
            MetronCredit(10, "Scott Snyder", listOf(MetronGeneric(1, "Writer"))),
            MetronCredit(11, "Nick Dragotta", listOf(MetronGeneric(2, "Artist"), MetronGeneric(3, "Cover"))),
            MetronCredit(12, "Frank Martin", listOf(MetronGeneric(4, "Colorist"))),
        ),
        variants = listOf(MetronVariant("Cover B Jim Lee", "76194138548000121", "https://static.metron.cloud/b.jpg")),
    )

    @Test
    fun testMapsIssueDetail() {
        // When
        val comic = MetronMapper.asComicBook(issue)

        // Then
        assertEquals("Absolute Batman #1", comic.displayTitle)
        assertEquals("Absolute Batman", comic.series.sortName) // blank sort_name falls back to name
        assertEquals("2024-10-09", comic.storeDate.toString())
        assertEquals("The Zoo, Part One", comic.title)
        assertEquals(listOf("Scott Snyder"), comic.writers.map { it.name })
        assertEquals(listOf("Nick Dragotta"), comic.artists.map { it.name })
        assertEquals(listOf("Nick Dragotta"), comic.coverArtists.map { it.name })
        assertEquals(setOf(ComicBookCreatorRole.COLORIST), comic.credits.single { it.comicBookCreator.name == "Frank Martin" }.roles)
        assertEquals(listOf("The Zoo"), comic.storyArcs.map { it.name })
        assertEquals("Cover B Jim Lee", comic.variantCovers.single().name)
    }
}
