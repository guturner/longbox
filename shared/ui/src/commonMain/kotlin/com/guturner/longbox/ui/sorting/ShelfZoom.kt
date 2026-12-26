package com.guturner.longbox.ui.sorting

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.guturner.longbox.domain.sorting.constants.ContainerFillLevel
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.entities.ShelfLayout
import com.guturner.longbox.ui.FillingUpOnDark
import com.guturner.longbox.ui.FillingUpOnLight
import com.guturner.longbox.ui.NearlyFullOnDark
import com.guturner.longbox.ui.NearlyFullOnLight

/**
 * How close the shelves are (FEAT-34): how many containers fit across the screen, and so how much
 * each one shows. Pinch, or Ctrl/⌘ + mouse wheel, to change it; each device keeps its own.
 */
enum class ShelfZoom(
    val slotsAcross: Int,
    val detail: PillDetail,
) {
    DETAILED(
        slotsAcross = 2,
        detail = PillDetail(
            vertical = false,
            nameSize = NameSize.LARGE,
            showKind = true,
            showFill = true,
            showMenu = true,
            height = 132.dp,
            pictureSize = 72.dp,
        ),
    ),
    STANDARD(
        slotsAcross = 3,
        detail = PillDetail(
            vertical = false,
            nameSize = NameSize.MEDIUM,
            showKind = true,
            showFill = true,
            showMenu = true,
            height = 84.dp,
            pictureSize = 40.dp,
        ),
    ),
    COMPACT(
        slotsAcross = 4,
        detail = PillDetail(
            vertical = true,
            nameSize = NameSize.SMALL,
            showKind = false,
            showFill = false,
            showMenu = true,
            height = 96.dp,
            pictureSize = 40.dp,
        ),
    ),
    DENSE(
        slotsAcross = 5,
        detail = PillDetail(
            vertical = true,
            nameSize = NameSize.TINY,
            showKind = false,
            showFill = false,
            showMenu = false,
            height = 84.dp,
            pictureSize = 36.dp,
        ),
    ),
    OVERVIEW(
        slotsAcross = 6,
        detail = PillDetail(
            vertical = true,
            nameSize = NameSize.TINY,
            showKind = false,
            showFill = false,
            showMenu = false,
            height = 76.dp,
            pictureSize = 32.dp,
        ),
    ),

    /** Two thirds of a shelf across (FEAT-50). */
    WIDE(
        slotsAcross = 8,
        detail = PillDetail(
            vertical = true,
            nameSize = NameSize.TINY,
            showKind = false,
            showFill = false,
            showMenu = false,
            height = 68.dp,
            pictureSize = 28.dp,
        ),
    ),

    /** A whole shelf across, no scrolling sideways (FEAT-50). */
    WHOLE_SHELF(
        slotsAcross = ShelfLayout.SLOTS_PER_SHELF,
        detail = PillDetail(
            vertical = true,
            nameSize = NameSize.TINY,
            showKind = false,
            showFill = false,
            showMenu = false,
            height = 60.dp,
            pictureSize = 24.dp,
        ),
    ),
    ;

    /** One step closer: fewer containers across, each showing more. */
    val zoomedIn: ShelfZoom get() = entries.getOrElse(ordinal - 1) { this }

    /** One step further away: more containers across, each showing less. */
    val zoomedOut: ShelfZoom get() = entries.getOrElse(ordinal + 1) { this }

    companion object {
        /** Three across, as the shelf was before it could zoom. */
        val DEFAULT = STANDARD
    }
}

/** What a container pill shows at one [ShelfZoom]. The comic count shows at every zoom. */
data class PillDetail(
    /** Picture above the name (narrow pills) rather than beside it. */
    val vertical: Boolean,
    val nameSize: NameSize,
    val showKind: Boolean,
    /** A fill bar with "108/150 · 72%"; otherwise just the count. */
    val showFill: Boolean,
    /** The ⋮ menu (rename, label, remove); too small to tap when zoomed far out. */
    val showMenu: Boolean,
    val height: Dp,
    val pictureSize: Dp,
)

enum class NameSize {
    LARGE,
    MEDIUM,
    SMALL,
    TINY,
}

/**
 * How full [container] is, from 0 to 1, or null for a stack, which has no limit. Its dividers take room (FEAT-47), so
 * a box with no room left for comics is full.
 */
internal fun fillFraction(container: Container): Float? = container.capacity?.let { capacity ->
    if (capacity == 0) 1f else (container.entryCount.toFloat() / capacity).coerceIn(0f, 1f)
}

/** The count with the fill level: "108/148 · 72%" (a 150-comic box with two dividers), or "18 comics" for a stack. */
internal fun fillText(container: Container): String {
    val capacity = container.capacity ?: return if (container.entryCount == 1) "1 comic" else "${container.entryCount} comics"
    return "${container.entryCount}/$capacity · ${fillPercent(container)}%"
}

/** How full [container] is as the whole-number percent its label shows, over 100 if overfilled; null for a stack. */
internal fun fillPercent(container: Container): Int? = container.capacity?.let { capacity ->
    if (capacity == 0) 100 else container.entryCount * 100 / capacity
}

/**
 * The fill label's colour at [level]: amber from 80% full, red from 95% (FIX-72); null keeps the
 * label's usual colour. [onDark] picks the shade that reads on a dark background.
 */
internal fun fillLabelColor(
    level: ContainerFillLevel,
    onDark: Boolean,
): Color? = when (level) {
    ContainerFillLevel.ROOMY -> null
    ContainerFillLevel.FILLING_UP -> if (onDark) FillingUpOnDark else FillingUpOnLight
    ContainerFillLevel.NEARLY_FULL -> if (onDark) NearlyFullOnDark else NearlyFullOnLight
}

/** [fillLabelColor] for a label on the theme's surface (sheets and dialogs), light or dark. */
@Composable
internal fun fillLabelColorOnSurface(container: Container): Color? =
    fillLabelColor(container.fillLevel, onDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f)

/** The count where there's little room: "108/150", or "18" for a stack. */
internal fun compactCount(container: Container): String = container.capacity?.let { "${container.entryCount}/$it" } ?: "${container.entryCount}"

/**
 * How many slots every shelf shows: as many as fit across at [zoom], or more if any shelf holds a
 * container further along, in which case the shelves scroll sideways together.
 */
internal fun slotsShown(
    shelves: List<List<Any?>>,
    zoom: ShelfZoom,
): Int {
    val furthest = shelves.maxOfOrNull { shelf -> shelf.indexOfLast { it != null } + 1 } ?: 0
    return maxOf(zoom.slotsAcross, furthest).coerceAtMost(ShelfLayout.SLOTS_PER_SHELF)
}

enum class ZoomStep {
    IN,
    OUT,
}

/** Turns pinches and Ctrl + wheel turns into one zoom step at a time. */
internal class ShelfZoomStepper {
    private var pinched = 1f
    private var lastWheelStepMillis: Long? = null

    /** Fingers moved apart by [zoom] (above 1) or together (below 1) since the last event. */
    fun pinch(zoom: Float): ZoomStep? {
        pinched *= zoom
        val step = when {
            pinched >= PINCH_PER_STEP -> ZoomStep.IN
            pinched <= 1 / PINCH_PER_STEP -> ZoomStep.OUT
            else -> null
        }
        if (step != null) pinched = 1f
        return step
    }

    fun endPinch() {
        pinched = 1f
    }

    /**
     * The wheel turned by [deltaY] (negative is away from you, which zooms in, as in maps). A wheel
     * or trackpad sends many events per turn, so only one step is taken per [WHEEL_STEP_MILLIS].
     */
    fun wheel(
        deltaY: Float,
        atMillis: Long,
    ): ZoomStep? {
        if (deltaY == 0f) return null
        val last = lastWheelStepMillis
        if (last != null && atMillis - last < WHEEL_STEP_MILLIS) return null
        lastWheelStepMillis = atMillis
        return if (deltaY < 0) ZoomStep.IN else ZoomStep.OUT
    }

    companion object {
        /** How far apart fingers must spread (or close) for one step. */
        const val PINCH_PER_STEP = 1.25f
        const val WHEEL_STEP_MILLIS = 150L
    }
}

/**
 * Zooms on a two-finger pinch or Ctrl/⌘ + wheel. One finger and a plain wheel still scroll, and a
 * long press still drags a container: only those two gestures are taken from the shelves.
 */
internal fun Modifier.shelfZoomGestures(onZoom: (ZoomStep) -> Unit): Modifier = pointerInput(Unit) {
    val stepper = ShelfZoomStepper()
    awaitEachGesture {
        do {
            // Initial pass: seen before the shelves' own scrolling, so it can be taken from them.
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val modifiers = event.keyboardModifiers
            if (event.type == PointerEventType.Scroll && (modifiers.isCtrlPressed || modifiers.isMetaPressed)) {
                val change = event.changes.first()
                stepper.wheel(event.changes.sumOf { it.scrollDelta.y.toDouble() }.toFloat(), change.uptimeMillis)?.let(onZoom)
                event.changes.forEach { it.consume() }
            } else if (event.changes.count { it.pressed } >= 2) {
                stepper.pinch(event.calculateZoom())?.let(onZoom)
                event.changes.forEach { it.consume() }
            }
        } while (event.changes.any { it.pressed })
        stepper.endPinch()
    }
}

/** One press of an arrow key on the shelves (FIX-73). */
enum class PanStep {
    LEFT,
    RIGHT,
}

/** Which way [key] pans the shelves: the left and right arrows; null for any other key. */
internal fun shelfPanFor(key: Key): PanStep? = when (key) {
    Key.DirectionLeft -> PanStep.LEFT
    Key.DirectionRight -> PanStep.RIGHT
    else -> null
}

/**
 * Where the shelves scroll to for one [step], from [currentPx]: to the next container's edge, so
 * each press shows one more container on that side and lines them up again after a drag or a
 * trackpad swipe left them part way. [slotPx] is one container plus the gap after it; the result
 * stays within 0..[maxPx].
 */
internal fun shelfPanTarget(
    currentPx: Int,
    maxPx: Int,
    slotPx: Int,
    step: PanStep,
): Int {
    val slot = slotPx.coerceAtLeast(1)
    val target = when (step) {
        PanStep.RIGHT -> (currentPx / slot + 1) * slot
        PanStep.LEFT -> if (currentPx % slot == 0) currentPx - slot else currentPx / slot * slot
    }
    return target.coerceIn(0, maxOf(maxPx, 0))
}

/**
 * Pans the shelves with the left and right arrow keys, for desktop and web, where there's no swipe
 * (FIX-73). Takes only those two keys, while the shelves (or a container on them) have the keyboard.
 */
internal fun Modifier.shelfPanKeys(onPan: (PanStep) -> Unit): Modifier = onKeyEvent { event ->
    val step = shelfPanFor(event.key) ?: return@onKeyEvent false
    if (event.type == KeyEventType.KeyDown) onPan(step)
    true
}
