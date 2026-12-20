package com.guturner.longbox.ui.collecting

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs

/**
 * Turns mouse wheel and trackpad scrolling into pages of the box view (FIX-89): on desktop and web there's no swipe, so
 * the wheel flips through the comics instead, one per notch. A wheel or trackpad sends a burst of events for one turn,
 * so only one step is taken per [WHEEL_STEP_MILLIS], as the shelves' wheel zoom does.
 */
internal class BoxWheelStepper {
    private var lastStepMillis: Long? = null

    /**
     * The wheel turned by [deltaX] and [deltaY]; whichever is larger counts, so a vertical wheel and a sideways trackpad
     * swipe both work. Down or right is the next comic (+1), up or left the one before (-1); null for no step.
     */
    fun wheel(
        deltaX: Float,
        deltaY: Float,
        atMillis: Long,
    ): Int? {
        val delta = if (abs(deltaX) > abs(deltaY)) deltaX else deltaY
        if (delta == 0f) return null
        val last = lastStepMillis
        if (last != null && atMillis - last < WHEEL_STEP_MILLIS) return null
        lastStepMillis = atMillis
        return if (delta > 0) 1 else -1
    }

    companion object {
        const val WHEEL_STEP_MILLIS = 150L
    }
}

/**
 * Pages the box view with the mouse wheel (FIX-89), [onStep] told +1 for the next comic or -1 for the one before. The
 * wheel is taken before the pager sees it, so it doesn't also nudge the pager part way; touch is left alone.
 */
internal fun Modifier.boxWheelPaging(onStep: (Int) -> Unit): Modifier = pointerInput(Unit) {
    val stepper = BoxWheelStepper()
    awaitEachGesture {
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type == PointerEventType.Scroll) {
                val deltaX = event.changes.sumOf { it.scrollDelta.x.toDouble() }.toFloat()
                val deltaY = event.changes.sumOf { it.scrollDelta.y.toDouble() }.toFloat()
                stepper.wheel(deltaX, deltaY, event.changes.first().uptimeMillis)?.let(onStep)
                event.changes.forEach { it.consume() }
            }
        } while (event.changes.any { it.pressed })
    }
}
