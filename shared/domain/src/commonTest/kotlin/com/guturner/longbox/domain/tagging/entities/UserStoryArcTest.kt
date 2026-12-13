package com.guturner.longbox.domain.tagging.entities

import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.constants.UserStoryArcColor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** FEAT-33: arcs of the user's own have Metron's fields, plus a colour. */
class UserStoryArcTest {

    private val draft = UserStoryArcDraft("Knightfall", "Bane breaks the Bat.", "https://example.com/knightfall.jpg", UserStoryArcColor.RED)

    @Test
    fun testAWellFormedArcCanBeSaved() {
        // Then
        assertNull(draft.problem)
        assertNull(UserStoryArcDraft("Knightfall").problem)
        assertNull(draft.copy(imageUrl = "http://example.com/a.png").problem)
    }

    @Test
    fun testAnArcNeedsAName() {
        // Then
        assertEquals("Give the arc a name.", UserStoryArcDraft("   ").problem)
    }

    @Test
    fun testNamesAndDescriptionsHaveALimit() {
        // Then
        assertNull(UserStoryArcDraft("a".repeat(100)).problem)
        assertEquals("Arc names are up to 100 characters.", UserStoryArcDraft("a".repeat(101)).problem)
        assertEquals("Descriptions are up to 2000 characters.", draft.copy(description = "a".repeat(2_001)).problem)
    }

    @Test
    fun testTheImageMustBeAWebAddress() {
        // Then
        val message = "The image has to be a web address (https://…)."
        assertEquals(message, draft.copy(imageUrl = "javascript:alert(1)").problem)
        assertEquals(message, draft.copy(imageUrl = "file:///etc/passwd").problem)
        assertEquals(message, draft.copy(imageUrl = "https://example.com/a b.png").problem)
        assertEquals(message, draft.copy(imageUrl = "https://example.com/" + "a".repeat(500)).problem)
    }

    @Test
    fun testASavedMetronArcNeedsARealId() {
        // Then
        assertEquals("That arc isn't in the catalog.", UserStoryArcDraft("Knightfall", catalogId = StoryArcId(0)).problem)
        assertNull(UserStoryArcDraft("Knightfall", catalogId = StoryArcId(42)).problem)
    }

    @Test
    fun testTrimmedDropsSpacesAndBlankFields() {
        // When
        val trimmed = UserStoryArcDraft("  Knightfall ", "  ", " https://example.com/a.png ").trimmed()

        // Then
        assertEquals(UserStoryArcDraft("Knightfall", null, "https://example.com/a.png"), trimmed)
        assertNull(UserStoryArcDraft(" Knightfall ", imageUrl = "   ").problem)
    }

    @Test
    fun testAnArcGivesItsRefAndItsFields() {
        // Given
        val arc = UserStoryArc(UserStoryArcId("a1"), "Knightfall", "Bane breaks the Bat.", null, UserStoryArcColor.RED, StoryArcId(42))

        // Then
        assertEquals(UserStoryArcRef(UserStoryArcId("a1"), "Knightfall", UserStoryArcColor.RED, StoryArcId(42)), arc.ref)
        assertEquals(UserStoryArcDraft("Knightfall", "Bane breaks the Bat.", null, UserStoryArcColor.RED, StoryArcId(42)), arc.draft)
        assertEquals("Knightfall", arc.displayName)
    }

    @Test
    fun testAnAliasIsTheNameTheUserGoesBy() {
        // Given
        val arc = UserStoryArc(UserStoryArcId("a1"), "Knightfall", catalogId = StoryArcId(42), alias = "Bane Saga")

        // Then: the arc keeps the catalog's name, and its draft carries the alias to edit
        assertEquals("Bane Saga", arc.displayName)
        assertEquals("Knightfall", arc.name)
        assertEquals("Bane Saga", arc.draft.alias)
    }

    @Test
    fun testTrimmedDropsABlankAliasOrOneSameAsTheName() {
        // Then
        assertEquals("Bane Saga", UserStoryArcDraft("Knightfall", alias = "  Bane Saga ").trimmed().alias)
        assertNull(UserStoryArcDraft("Knightfall", alias = "   ").trimmed().alias)
        assertNull(UserStoryArcDraft(" Knightfall", alias = "Knightfall ").trimmed().alias)
    }

    @Test
    fun testAliasesHaveTheNamesLimit() {
        // Then
        assertNull(UserStoryArcDraft("Knightfall", alias = "a".repeat(100)).problem)
        assertEquals("Aliases are up to 100 characters.", UserStoryArcDraft("Knightfall", alias = "a".repeat(101)).problem)
    }
}
