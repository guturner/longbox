package com.guturner.longbox.ui.tagging

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** FIX-97: the arc sheet is still open, for the same comics, after a trip to the arcs page. */
@OptIn(ExperimentalTestApi::class)
class ArcSheetVisibilityTest {

    private val e1 = ComicBookCollectionEntryId("e1")
    private val e2 = ComicBookCollectionEntryId("e2")

    private val saverScope = SaverScope { true }

    private fun saveAndRestore(visibility: ArcSheetVisibility): ArcSheetVisibility {
        val saved = with(ArcSheetVisibility.saver) { saverScope.save(visibility) }!!
        return ArcSheetVisibility.saver.restore(saved)!!
    }

    @Test
    fun testItStartsClosed() {
        // Given
        val visibility = ArcSheetVisibility()

        // Then
        assertFalse(visibility.isOpen)
        assertNull(visibility.entryIds)
    }

    @Test
    fun testOpeningShowsItForThoseComics() {
        // Given
        val visibility = ArcSheetVisibility()

        // When
        visibility.open(listOf(e1, e2))

        // Then
        assertTrue(visibility.isOpen)
        assertEquals(listOf(e1, e2), visibility.entryIds)
    }

    @Test
    fun testLeavingForTheArcsPageClosesItUntilTheReturn() {
        // Given
        val visibility = ArcSheetVisibility().apply { open(listOf(e1)) }

        // When
        visibility.leaveForArcsPage()

        // Then
        assertFalse(visibility.isOpen)

        // When
        val reopened = visibility.returnFromArcsPage()

        // Then
        assertTrue(reopened)
        assertEquals(listOf(e1), visibility.entryIds)
    }

    @Test
    fun testItOnlyReopensOnce() {
        // Given
        val visibility = ArcSheetVisibility().apply {
            open(listOf(e1))
            leaveForArcsPage()
            returnFromArcsPage()
            close()
        }

        // When
        val reopened = visibility.returnFromArcsPage()

        // Then
        assertFalse(reopened)
        assertFalse(visibility.isOpen)
    }

    @Test
    fun testComingBackWithoutLeavingDoesNothing() {
        // Given
        val visibility = ArcSheetVisibility()

        // When
        val reopened = visibility.returnFromArcsPage()

        // Then
        assertFalse(reopened)
        assertFalse(visibility.isOpen)
    }

    @Test
    fun testLeavingWhileClosedDoesntOpenItOnReturn() {
        // Given
        val visibility = ArcSheetVisibility()

        // When
        visibility.leaveForArcsPage()

        // Then
        assertFalse(visibility.returnFromArcsPage())
        assertFalse(visibility.isOpen)
    }

    @Test
    fun testDismissingForgetsTheComics() {
        // Given
        val visibility = ArcSheetVisibility().apply { open(listOf(e1)) }

        // When
        visibility.close()

        // Then
        assertFalse(visibility.isOpen)
        assertFalse(saveAndRestore(visibility).isOpen)
    }

    @Test
    fun testAnOpenSheetIsSavedAndRestored() {
        // Given
        val visibility = ArcSheetVisibility().apply { open(listOf(e1, e2)) }

        // When
        val restored = saveAndRestore(visibility)

        // Then
        assertEquals(listOf(e1, e2), restored.entryIds)
        assertFalse(restored.returnFromArcsPage())
    }

    @Test
    fun testATripToTheArcsPageIsSavedAndRestored() {
        // Given
        val visibility = ArcSheetVisibility().apply {
            open(listOf(e1, e2))
            leaveForArcsPage()
        }

        // When
        val restored = saveAndRestore(visibility)

        // Then
        assertFalse(restored.isOpen)
        assertTrue(restored.returnFromArcsPage())
        assertEquals(listOf(e1, e2), restored.entryIds)
    }

    @Test
    fun testTheScreenReopensTheSheetAndCatchesUpWhenItComesBack() = runComposeUiTest {
        // Given: a screen kept on a back stack the way navigation keeps it
        var onArcsPage by mutableStateOf(false)
        var catchUps = 0
        var visibility: ArcSheetVisibility? = null
        setContent {
            val backStack = rememberSaveableStateHolder()
            if (onArcsPage) {
                Text("Arcs page")
            } else {
                backStack.SaveableStateProvider("comic") {
                    val sheet = rememberArcSheetVisibility(onReturnFromArcsPage = { catchUps++ })
                    visibility = sheet
                    Text(if (sheet.isOpen) "Sheet for ${sheet.entryIds?.size}" else "No sheet")
                }
            }
        }
        runOnIdle { visibility!!.open(listOf(e1, e2)) }
        onNodeWithText("Sheet for 2").assertIsDisplayed()

        // When: + New arc goes to the arcs page
        runOnIdle {
            visibility!!.leaveForArcsPage()
            onArcsPage = true
        }
        onNodeWithText("Arcs page").assertIsDisplayed()

        // When: back to the comic
        runOnIdle { onArcsPage = false }

        // Then: the sheet is open again for the same comics, and the arcs list caught up once
        onNodeWithText("Sheet for 2").assertIsDisplayed()
        assertEquals(1, catchUps)
    }

    @Test
    fun testTheScreenDoesntCatchUpWhenTheSheetWasClosed() = runComposeUiTest {
        // Given
        var away by mutableStateOf(false)
        var catchUps = 0
        setContent {
            val backStack = rememberSaveableStateHolder()
            if (away) {
                Text("Elsewhere")
            } else {
                backStack.SaveableStateProvider("comic") {
                    val sheet = rememberArcSheetVisibility(onReturnFromArcsPage = { catchUps++ })
                    Text(if (sheet.isOpen) "Sheet" else "No sheet")
                }
            }
        }

        // When: off to another page and back, with no sheet open
        runOnIdle { away = true }
        runOnIdle { away = false }

        // Then
        onNodeWithText("No sheet").assertIsDisplayed()
        assertEquals(0, catchUps)
    }
}
