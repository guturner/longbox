package com.guturner.longbox.ui.collecting

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.guturner.longbox.presentation.sorting.timeline.CollectionTimeline
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** How long the scroll bar stays after the grid stops, before it fades (FEAT-43). */
internal const val TIMELINE_FADE_DELAY_MS = 1_500L

private val ThumbHeight = 40.dp
private val TrackWidth = 56.dp

/**
 * The library's vertical timeline scroll bar (FEAT-43). It shows while [gridState] scrolls or the bar is dragged, and
 * fades out [TIMELINE_FADE_DELAY_MS] after. With a [timeline] it reads the top sort level: the letters in view to
 * drag between, or the range of issue numbers or years from top to bottom, with a bubble naming where the drag is.
 * Without one (no user sort) it's a plain draggable bar.
 */
@Composable
internal fun TimelineScrollbar(
    gridState: LazyGridState,
    itemCount: Int,
    timeline: CollectionTimeline?,
    modifier: Modifier = Modifier,
) {
    var dragging by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }
    val active = (gridState.isScrollInProgress || dragging) && (gridState.canScrollForward || gridState.canScrollBackward)
    LaunchedEffect(active) {
        if (active) {
            shown = true
        } else {
            delay(TIMELINE_FADE_DELAY_MS)
            shown = false
        }
    }
    val scope = rememberCoroutineScope()

    AnimatedVisibility(visible = shown && itemCount > 1, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        BoxWithConstraints(Modifier.fillMaxHeight().width(TrackWidth).padding(vertical = 8.dp).testTag(TIMELINE_SCROLLBAR_TAG)) {
            val trackPx = constraints.maxHeight.toFloat()
            val first = gridState.firstVisibleItemIndex
            val thumbTop = (maxHeight - ThumbHeight) * thumbFraction(first, itemCount)

            fun jumpTo(y: Float) {
                val target = timelineTarget(y / trackPx, itemCount, timeline)
                scope.launch { gridState.scrollToItem(target) }
            }

            Box(
                Modifier
                    .fillMaxHeight()
                    .width(TrackWidth)
                    .pointerInput(itemCount, timeline) {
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
                // Letters spread evenly down the track, so each is as easy to reach as the next; a range shows its ends.
                if (timeline != null) {
                    when (timeline.style) {
                        CollectionTimeline.Style.LETTERS -> Column(
                            Modifier.fillMaxHeight().align(Alignment.CenterStart),
                            verticalArrangement = Arrangement.SpaceEvenly,
                        ) {
                            timeline.sections.forEach { TimelineLabel(it.label) }
                        }

                        CollectionTimeline.Style.RANGE -> Column(
                            Modifier.fillMaxHeight().align(Alignment.CenterStart),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            TimelineLabel(timeline.first.orEmpty())
                            TimelineLabel(timeline.last.orEmpty())
                        }
                    }
                }
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(y = thumbTop)
                        .padding(end = 4.dp)
                        .size(width = 6.dp, height = ThumbHeight)
                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(3.dp)),
                )
            }

            // Where the drag is, beside the thumb.
            val bubble = timeline?.labelAt(first)
            if (dragging && bubble != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.align(Alignment.TopEnd).offset(x = (-TrackWidth), y = thumbTop),
                ) {
                    Text(
                        bubble,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TimelineLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp),
    )
}

internal const val TIMELINE_SCROLLBAR_TAG = "timelineScrollbar"

/** How far down the track the thumb sits with [firstVisible] at the top of the grid, 0 to 1. */
internal fun thumbFraction(
    firstVisible: Int,
    itemCount: Int,
): Float = if (itemCount <= 1) 0f else (firstVisible.toFloat() / (itemCount - 1)).coerceIn(0f, 1f)

/**
 * The comic a drag [fraction] of the way down the track lands on. Letters split the track evenly, one slot each, and
 * land on their first comic; otherwise the track maps straight onto the comics.
 */
internal fun timelineTarget(
    fraction: Float,
    itemCount: Int,
    timeline: CollectionTimeline?,
): Int {
    if (itemCount <= 0) return 0
    val f = fraction.coerceIn(0f, 1f)
    val sections = timeline?.sections.orEmpty()
    if (timeline?.style == CollectionTimeline.Style.LETTERS && sections.isNotEmpty()) {
        return sections[(f * sections.size).toInt().coerceAtMost(sections.size - 1)].index
    }
    return (f * (itemCount - 1)).roundToInt()
}
