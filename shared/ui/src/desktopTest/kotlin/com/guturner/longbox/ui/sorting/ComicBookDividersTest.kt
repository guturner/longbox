package com.guturner.longbox.ui.sorting

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.sorting.constants.ComicBookDividerColor
import com.guturner.longbox.domain.sorting.entities.ComicBookDivider
import com.guturner.longbox.domain.sorting.entities.ComicBookDividerDraft
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** FEAT-47: dividers in the box view, and the dialog that adds and changes them. */
@OptIn(ExperimentalTestApi::class)
class ComicBookDividersTest {

    private val owls = ComicBookDivider(ComicBookDividerId("d"), "1.1 Owls", ComicBookDividerColor.PINK, 0)

    @Test
    fun testEachColourHasItsArtworkAndSwatch() {
        // Then: six of each, all different
        assertEquals(6, ComicBookDividerColor.entries.map(::dividerArtwork).toSet().size)
        assertEquals(6, ComicBookDividerColor.entries.map(::dividerSwatch).toSet().size)
    }

    @Test
    fun testADividerIsReadOutByItsTitle() = runComposeUiTest {
        // Given
        setContent { ComicBookDividerCover(owls) }

        // Then
        onNodeWithContentDescription("Divider: 1.1 Owls").assertIsDisplayed()
        assertEquals("Divider", dividerDescription(owls.copy(title = "")))
    }

    @Test
    fun testAddingStopsTheTitleAtTwelveLetters() = runComposeUiTest {
        // Given
        val saved = mutableListOf<ComicBookDividerDraft>()
        setContent { ComicBookDividerDialog(divider = null, onSave = { saved += it }, onRemove = null, onDismiss = {}) }

        // When
        onNodeWithText("Title (optional)").performTextInput("1.1 - Court of Owls")
        onNodeWithContentDescription("green").performClick()
        onNodeWithText("Add").performClick()

        // Then
        assertEquals(listOf(ComicBookDividerDraft("1.1 - Court", ComicBookDividerColor.GREEN)), saved)
        onNodeWithText("Remove").assertDoesNotExist()
    }

    @Test
    fun testEditingOffersRemove() = runComposeUiTest {
        // Given
        var removed = false
        setContent { ComicBookDividerDialog(divider = owls, onSave = {}, onRemove = { removed = true }, onDismiss = {}) }

        // When
        onNodeWithText("Remove").performClick()

        // Then
        assertTrue(removed)
        onNodeWithText("Edit divider").assertIsDisplayed()
    }
}
