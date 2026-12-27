package com.guturner.longbox.domain.common

import com.guturner.longbox.domain.collecting.entities.IssueDetails
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IntegrationIdTest {

    @Test
    fun testParse() {
        assertEquals(IntegrationId.COMICVINE, IntegrationId.parse(" ComicVine "))
        assertEquals(IntegrationId("my-catalog2"), IntegrationId.parse("my-catalog2"))
        assertNull(IntegrationId.parse(null))
        assertNull(IntegrationId.parse("2catalog"))
        assertNull(IntegrationId.parse("comic vine"))
        assertNull(IntegrationId.parse("x".repeat(33)))
    }

    @Test
    fun testDisplayName() {
        assertEquals("ComicVine", IntegrationId.COMICVINE.displayName)
        assertEquals("Metron", IntegrationId.METRON.displayName)
        assertEquals("eBay", IntegrationId.EBAY.displayName)
        assertEquals("Gcd", IntegrationId("gcd").displayName)
        assertEquals("comicvine", IntegrationId.COMICVINE.toString())
    }

    @Test
    fun testStoryArcIdsCarryTheirSource() {
        // Given
        val metron = StoryArcId(2071)
        val comicVine = StoryArcId(2071, IntegrationId.COMICVINE)

        // Then: same number, different arcs
        assertFalse(metron == comicVine)
        assertNull(metron.sourceName, "Metron's is left out, as before FEAT-45")
        assertEquals("comicvine", comicVine.sourceName)
        assertEquals(metron, StoryArcId.of(2071, null))
        assertEquals(metron, StoryArcId.of(2071, "not a source"))
        assertEquals(comicVine, StoryArcId.of(2071, "comicvine"))
    }

    @Test
    fun testIssueDetails() {
        val arc = StoryArcRef(StoryArcId(1), "Arc")
        assertFalse(IssueDetails.NONE.hasSummary)
        assertFalse(IssueDetails.NONE.hasStoryArcs)
        assertFalse(IssueDetails(" ", emptyList()).hasSummary)
        assertFalse(IssueDetails(" ", emptyList()).hasStoryArcs)
        assertTrue(IssueDetails("Summary.", listOf(arc)).hasSummary)
        assertTrue(IssueDetails("Summary.", listOf(arc)).hasStoryArcs)
    }

    @Test
    fun testNoNameIsNoIntegration() {
        // Then
        assertNull(IntegrationId.parse(null))
        assertNull(IntegrationId.parse("  "))
        assertEquals("Marvel", IntegrationId("marvel").displayName)
    }
}
