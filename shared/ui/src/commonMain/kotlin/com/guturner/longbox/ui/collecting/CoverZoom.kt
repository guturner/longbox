package com.guturner.longbox.ui.collecting

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size

/**
 * How far a full-screen cover is zoomed and panned (FIX-67). Zooming keeps whatever is in the
 * middle of the screen in the middle, and the cover can't be panned off the screen.
 */
@Stable
internal class CoverZoom {
    var scale by mutableFloatStateOf(MIN_SCALE)
        private set

    /** How far the cover is moved from the middle of the screen, in pixels. */
    var offset by mutableStateOf(Offset.Zero)
        private set

    /** The screen the cover is shown on. */
    var viewport by mutableStateOf(Size.Zero)

    fun zoomTo(target: Float) {
        val next = target.coerceIn(MIN_SCALE, MAX_SCALE)
        // The point in the middle of the screen sits at -offset / scale on the cover; keep it there.
        offset = clamped(offset * (next / scale), next)
        scale = next
    }

    fun zoomBy(factor: Float) = zoomTo(scale * factor)

    fun panBy(delta: Offset) {
        offset = clamped(offset + delta, scale)
    }

    /** One wheel notch: away from you zooms in, towards you zooms out. */
    fun wheel(deltaY: Float) {
        if (deltaY < 0) {
            zoomBy(WHEEL_STEP)
        } else if (deltaY > 0) {
            zoomBy(1 / WHEEL_STEP)
        }
    }

    private fun clamped(
        value: Offset,
        atScale: Float,
    ): Offset {
        val maxX = (atScale - 1) * viewport.width / 2
        val maxY = (atScale - 1) * viewport.height / 2
        return Offset(value.x.coerceIn(-maxX, maxX), value.y.coerceIn(-maxY, maxY))
    }

    companion object {
        const val MIN_SCALE = 1f
        const val MAX_SCALE = 5f
        const val WHEEL_STEP = 1.2f
    }
}
