package com.guturner.longbox.server.collecting.clients.comicvine.mappers

import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.server.collecting.clients.comicvine.ComicVineClient
import com.guturner.longbox.server.collecting.clients.comicvine.ComicVineSamples
import com.guturner.longbox.server.collecting.clients.comicvine.dtos.ComicVineImage
import com.guturner.longbox.server.collecting.clients.comicvine.dtos.ComicVineIssue
import com.guturner.longbox.server.collecting.clients.comicvine.dtos.ComicVineRef
import com.guturner.longbox.server.collecting.clients.comicvine.dtos.ComicVineResponse
import com.guturner.longbox.server.collecting.clients.comicvine.dtos.ComicVineStoryArc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ComicVineMapperTest {

    private val dcKo = StoryArcId(61292, IntegrationId.COMICVINE)

    @Test
    fun testAnIssuesSummaryAndArcs() {
        // Given: DC K.O. #1, as ComicVine sends it
        val issue = ComicVineClient.json.decodeFromString(ComicVineResponse.serializer(ComicVineIssue.serializer()), ComicVineSamples.ISSUE).results!!

        // When
        val details = ComicVineMapper.asIssueDetails(issue)

        // Then
        assertEquals(
            "DC'S MAJOR 2025 EVENT IS HERE!\n\nThe Justice League’s only chance to defeat Darkseid is to enter a deadly tournament.\n\n" +
                "You want to get nuts? Let’s get nuts!",
            details.summary,
        )
        assertEquals(listOf(StoryArcRef(dcKo, "\"Justice League\" DC K.O.")), details.storyArcs)
    }

    @Test
    fun testTheDeckStandsInForAMissingDescription() {
        assertEquals("Short.", ComicVineMapper.asIssueDetails(ComicVineIssue(1, deck = " Short. ")).summary)
        assertNull(ComicVineMapper.asIssueDetails(ComicVineIssue(1, deck = " ")).summary)
    }

    @Test
    fun testAnArcPrefersItsDeck() {
        // Given
        val arc = ComicVineClient.json.decodeFromString(ComicVineResponse.serializer(ComicVineStoryArc.serializer()), ComicVineSamples.STORY_ARC).results!!

        // When
        val mapped = ComicVineMapper.asStoryArc(arc)

        // Then: the deck, not the reading order, and the biggest image
        assertEquals(dcKo, mapped.id)
        assertEquals(
            "DC greatest Heroes and Villains fight in a cosmic tournament to save the universe from Darkseid and crown a new King Omega.",
            mapped.description,
        )
        assertEquals("https://comicvine.gamespot.com/a/uploads/scale_large/9900116-large.jpg", mapped.imageUrl)
    }

    @Test
    fun testAnArcWithoutADeckUsesItsDescription() {
        // Given
        val arc = ComicVineStoryArc(7, " Owls ", deck = null, description = "<p>The Court rises.</p>", image = ComicVineImage(mediumUrl = "https://x/m.jpg"))

        // When
        val mapped = ComicVineMapper.asStoryArc(arc)

        // Then
        assertEquals("Owls", mapped.name)
        assertEquals("The Court rises.", mapped.description)
        assertEquals("https://x/m.jpg", mapped.imageUrl)
    }

    @Test
    fun testAnArcWithNoNameIsSkipped() {
        assertNull(ComicVineMapper.asStoryArcRef(ComicVineRef(1, " ")))
        assertNull(ComicVineMapper.asStoryArcRef(ComicVineRef(1, null)))
    }

    @Test
    fun testCreditsWithoutANameAndAnArcWithNothingButOneAreTidied() {
        // Given
        val issue = ComicVineIssue(
            1,
            storyArcCredits = listOf(ComicVineRef(1), ComicVineRef(2, " "), ComicVineRef(3, " Owls ")),
            characterCredits = listOf(ComicVineRef(4), ComicVineRef(5, ""), ComicVineRef(6, "Batman")),
        )

        // Then
        assertEquals(listOf("Owls"), ComicVineMapper.asIssueDetails(issue).storyArcs?.map { it.name })
        assertEquals(listOf("Batman"), ComicVineMapper.asIssueDetails(issue).characters?.map { it.name })
        val arc = ComicVineMapper.asStoryArc(ComicVineStoryArc(7, "Owls", deck = " "))
        assertNull(arc.description)
        assertNull(arc.imageUrl)
    }
}
