package com.guturner.longbox.ui.collecting

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlin.test.Test
import kotlin.test.assertEquals

class CoverZoomTest {

    private fun zoom() = CoverZoom().apply { viewport = Size(1000f, 800f) }

    @Test
    fun testStartsFittedToTheScreen() {
        // Then
        val zoom = zoom()
        assertEquals(1f, zoom.scale)
        assertEquals(Offset.Zero, zoom.offset)
    }

    @Test
    fun testZoomStaysBetweenFittedAndFiveTimes() {
        // Given
        val zoom = zoom()

        // Then
        zoom.zoomTo(9f)
        assertEquals(5f, zoom.scale)
        zoom.zoomTo(0.2f)
        assertEquals(1f, zoom.scale)
    }

    @Test
    fun testZoomingKeepsTheMiddleOfTheScreenInTheMiddle() {
        // Given: zoomed in 2x and moved so a point 100 px right of the cover's centre is in the middle
        val zoom = zoom()
        zoom.zoomTo(2f)
        zoom.panBy(Offset(-200f, 0f))

        // When
        zoom.zoomTo(4f)

        // Then: the same point is still in the middle (offset / scale stays the same)
        assertEquals(Offset(-400f, 0f), zoom.offset)
    }

    @Test
    fun testTheCoverCannotBePannedOffTheScreen() {
        // Given
        val zoom = zoom()
        zoom.zoomTo(2f)

        // When
        zoom.panBy(Offset(5_000f, -5_000f))

        // Then: half the extra width and height at most
        assertEquals(Offset(500f, -400f), zoom.offset)
    }

    @Test
    fun testAFittedCoverDoesNotPan() {
        // Given
        val zoom = zoom()

        // When
        zoom.panBy(Offset(50f, 50f))

        // Then
        assertEquals(Offset.Zero, zoom.offset)
    }

    @Test
    fun testZoomingOutPullsThePanBackIn() {
        // Given
        val zoom = zoom()
        zoom.zoomTo(3f)
        zoom.panBy(Offset(1_000f, 0f))

        // When
        zoom.zoomTo(1f)

        // Then
        assertEquals(Offset.Zero, zoom.offset)
    }

    @Test
    fun testTheWheelZoomsInAwayFromYouAndOutTowardsYou() {
        // Given
        val zoom = zoom()

        // When
        zoom.wheel(-1f)
        val zoomedIn = zoom.scale
        zoom.wheel(1f)

        // Then
        assertEquals(CoverZoom.WHEEL_STEP, zoomedIn)
        assertEquals(1f, zoom.scale, absoluteTolerance = 0.0001f)
    }

    @Test
    fun testAWheelEventWithNoMovementDoesNothing() {
        // Given
        val zoom = zoom()

        // When
        zoom.wheel(0f)

        // Then
        assertEquals(1f, zoom.scale)
    }
}
