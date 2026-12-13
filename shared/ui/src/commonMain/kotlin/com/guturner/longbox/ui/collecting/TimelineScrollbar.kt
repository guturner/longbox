package com.guturner.longbox.ui.collecting

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.guturner.longbox.presentation.sorting.timeline.CollectionTimeline
import com.guturner.longbox.ui.LongboxRainbow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** How long the scroll bar stays after the grid stops, before it fades (FEAT-43). */
internal const val TIMELINE_FADE_DELAY_MS = 1_500L

/** The fewest comics the scroll bar is offered for; with fewer it only crowds the grid (FEAT-43). */
internal const val TIMELINE_MIN_COMICS = 20

internal const val TIMELINE_SCROLLBAR_TAG = "timelineScrollbar"
internal const val TIMELINE_SEGMENT_LABEL_TAG = "timelineSegmentLabel"

private val ThumbHeight = 40.dp
private val TrackWidth = 56.dp
private val SegmentWidth = 4.dp

/** About how tall the segment label is, to keep it on the track at either end. */
private val LabelHeight = 32.dp

/** How faint the segments the grid isn't in are, beside the one it is in. */
private const val INACTIVE_SEGMENT_ALPHA = 0.35f

/** The first comic of the segment the grid is in, and that segment's color, for the grid to mark (FEAT-43). */
internal data class SegmentStart(
    val index: Int,
    val color: Color,
)

/** Segment [ordinal]'s color: the app's rainbow, top to bottom, round again past Neon Pink. */
internal fun timelineSegmentColor(ordinal: Int): Color = LongboxRainbow[ordinal.mod(LongboxRainbow.size)]

/**
 * The library's vertical timeline scroll bar (FEAT-43). It shows while [gridState] scrolls or the bar is dragged, and
 * fades out [TIMELINE_FADE_DELAY_MS] after. With a [timeline] the track is split into rainbow segments, one per
 * letter (or issue number, or year) of the top sort level, each as tall as its share of the comics; the segment the
 * grid is in is bright, with its letter beside it, and its first comic is reported to [onSegmentStartChange] (null
 * once the bar fades). Without one it's a plain draggable bar. It isn't offered at all for fewer than
 * [TIMELINE_MIN_COMICS] comics.
 */
@Composable
internal fun TimelineScrollbar(
    gridState: LazyGridState,
    itemCount: Int,
    timeline: CollectionTimeline?,
    modifier: Modifier = Modifier,
    onSegmentStartChange: (SegmentStart?) -> Unit = {},
) {
    var dragging by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }
    val offered = itemCount >= TIMELINE_MIN_COMICS
    val active = offered && (gridState.isScrollInProgress || dragging) && (gridState.canScrollForward || gridState.canScrollBackward)
    LaunchedEffect(active, offered) {
        if (active) {
            shown = true
        } else if (!offered) {
            shown = false
        } else {
            delay(TIMELINE_FADE_DELAY_MS)
            shown = false
        }
    }
    val scope = rememberCoroutineScope()

    val first = gridState.firstVisibleItemIndex
    val ordinal = timeline?.sectionAt(first)
    val segmentStart = if (timeline != null && ordinal != null) {
        SegmentStart(timeline.sections[ordinal].index, timelineSegmentColor(ordinal))
    } else {
        null
    }
    val report by rememberUpdatedState(onSegmentStartChange)
    LaunchedEffect(shown, segmentStart) { report(segmentStart.takeIf { shown }) }

    AnimatedVisibility(visible = shown && offered, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        BoxWithConstraints(Modifier.fillMaxHeight().width(TrackWidth).padding(vertical = 8.dp).testTag(TIMELINE_SCROLLBAR_TAG)) {
            val trackPx = constraints.maxHeight.toFloat()
            val thumbTop = (maxHeight - ThumbHeight) * thumbFraction(first, itemCount)
            val activeColor by animateColorAsState(segmentStart?.color ?: MaterialTheme.colorScheme.primary)
            val trackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f)

            fun jumpTo(y: Float) {
                val target = timelineTarget(y / trackPx, itemCount)
                scope.launch { gridState.scrollToItem(target) }
            }

            Box(
                Modifier
                    .fillMaxHeight()
                    .width(TrackWidth)
                    .pointerInput(itemCount) {
                        detectVerticalDragGestures(
                            onDragStart = { offset ->
                                dragging = true
                                jumpTo(offset.y)
                            },
                            onDragEnd = { dragging = false },
                            onDragCancel = { dragging = false },
                            onVerticalDrag = { change, _ ->
                                change.consume()
                                jumpTo(change.position.y)
                            },
                        )
                    },
            ) {
                // The track: rainbow segments, each as tall as its share of the comics, the grid's own one bright.
                Canvas(Modifier.align(Alignment.TopEnd).padding(end = 5.dp).fillMaxHeight().width(SegmentWidth)) {
                    val radius = CornerRadius(size.width / 2)
                    drawRoundRect(trackColor, cornerRadius = radius)
                    if (timeline != null) {
                        timeline.sections.indices.forEach { i ->
                            val (top, bottom) = segmentSpan(timeline.sections[i].index, timeline.endOf(i), itemCount)
                            drawRoundRect(
                                color = timelineSegmentColor(i).copy(alpha = if (i == ordinal) 1f else INACTIVE_SEGMENT_ALPHA),
                                topLeft = Offset(0f, top * size.height),
                                size = Size(size.width, ((bottom - top) * size.height).coerceAtLeast(1f)),
                                cornerRadius = radius,
                            )
                        }
                    }
                }
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(y = thumbTop)
                        .padding(end = 4.dp)
                        .size(width = 6.dp, height = ThumbHeight)
                        .background(activeColor, RoundedCornerShape(3.dp)),
                )
            }

            // The segment the grid is in, beside it on the track: B for Batman, then D for Dark Knight, then T for
            // Two-Face. It sits by the middle of its segment and slides to the next one.
            val label = timeline?.labelAt(first)
            if (timeline != null && ordinal != null && label != null) {
                val (top, bottom) = segmentSpan(timeline.sections[ordinal].index, timeline.endOf(ordinal), itemCount)
                val labelTop by animateDpAsState(segmentLabelTop(maxHeight, (top + bottom) / 2))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = activeColor,
                    contentColor = Color.White,
                    shadowElevation = 2.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = -(TrackWidth - 8.dp), y = labelTop),
                ) {
                    Text(
                        label,
                        style = if (dragging) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp).testTag(TIMELINE_SEGMENT_LABEL_TAG),
                    )
                }
            }
        }
    }
}

/** How far down the track the thumb sits with [firstVisible] at the top of the grid, 0 to 1. */
internal fun thumbFraction(
    firstVisible: Int,
    itemCount: Int,
): Float = if (itemCount <= 1) 0f else (firstVisible.toFloat() / (itemCount - 1)).coerceIn(0f, 1f)

/** The comic a drag [fraction] of the way down the track lands on: the track maps straight onto the comics. */
internal fun timelineTarget(
    fraction: Float,
    itemCount: Int,
): Int = if (itemCount <= 0) 0 else (fraction.coerceIn(0f, 1f) * (itemCount - 1)).roundToInt()

/** The top and bottom of the segment from comic [start] up to [end] (exclusive), as fractions of the track. */
internal fun segmentSpan(
    start: Int,
    end: Int,
    itemCount: Int,
): Pair<Float, Float> = if (itemCount <= 0) 0f to 0f else start.toFloat() / itemCount to end.toFloat() / itemCount

/** Where the segment label's top goes to sit by [center] (a fraction of the track), kept on a [trackHeight] track. */
internal fun segmentLabelTop(
    trackHeight: Dp,
    center: Float,
): Dp = (trackHeight * center - LabelHeight / 2).coerceIn(0.dp, (trackHeight - LabelHeight).coerceAtLeast(0.dp))
