package com.guturner.longbox.ui.collecting

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CoverViewerTest {

    private val zoom = CoverZoom()
    private var closed = false

    private fun ComposeUiTest.showCover() {
        setContent { CoverViewer(ComicBookCover("Cover A", imageUrl = null, upc = null), onClose = { closed = true }, zoom = zoom) }
    }

    @Test
    fun testTheWheelZoomsIn() = runComposeUiTest {
        // Given
        showCover()

        // When
        onNodeWithTag(COVER_VIEWER_TAG).performMouseInput { scroll(-1f) }

        // Then
        assertTrue(zoom.scale > 1f)
    }

    @Test
    fun testTheSliderZooms() = runComposeUiTest {
        // Given
        showCover()

        // When
        onNodeWithTag(COVER_ZOOM_SLIDER_TAG).performSemanticsAction(SemanticsActions.SetProgress) { it(3f) }

        // Then
        assertEquals(3f, zoom.scale)
    }

    @Test
    fun testTapToClose() = runComposeUiTest {
        // Given
        showCover()

        // When
        onNodeWithTag(COVER_VIEWER_TAG).performClick()

        // Then
        assertTrue(closed)
    }
}
