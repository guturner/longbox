package com.guturner.longbox.ui.collecting

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.PlatformServices
import com.guturner.longbox.ui.ScannerContent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CoverViewerTest {

    private val zoom = CoverZoom()
    private var closed = false

    /** The cover image asks the platform how to load its URL, as every screen does. */
    private val platform = object : PlatformServices {
        override suspend fun openSignIn(pageFor: suspend (returnTo: String) -> String?): String? = null

        override val scanner: ScannerContent? = null
    }

    private fun ComposeUiTest.showCover() {
        setContent {
            CompositionLocalProvider(LocalPlatform provides platform) {
                CoverViewer(ComicBookCover("Cover A", imageUrl = null, upc = null), onClose = { closed = true }, zoom = zoom)
            }
        }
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

    @Test
    fun testAPinchZoomsInAndLooksAround() = runComposeUiTest {
        // Given
        showCover()

        // When: two fingers apart
        onNodeWithTag(COVER_VIEWER_TAG).performTouchInput {
            pinch(center + Offset(-40f, 0f), center + Offset(-200f, 0f), center + Offset(40f, 0f), center + Offset(200f, 0f))
        }

        // Then
        assertTrue(zoom.scale > 1f)
        assertFalse(closed)
    }
}
