package com.guturner.longbox.ui.collecting

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.ui.components.CoverImage
import kotlin.math.roundToInt

/**
 * A cover filling the screen. Zoom with the mouse wheel, a pinch or the slider in the bottom-right
 * corner, drag to look around once zoomed in, and tap to close.
 */
@Composable
internal fun CoverViewer(
    cover: ComicBookCover,
    onClose: () -> Unit,
    zoom: CoverZoom = remember(cover) { CoverZoom() },
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.95f))
                .clickable(onClick = onClose)
                .testTag(COVER_VIEWER_TAG),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .onSizeChanged { zoom.viewport = it.toSize() }
                    // Before the graphics layer, so gestures are measured on the screen, not the zoomed cover.
                    .pointerInput(zoom) {
                        detectTransformGestures { _, pan, gestureZoom, _ ->
                            zoom.zoomBy(gestureZoom)
                            zoom.panBy(pan)
                        }
                    }
                    .pointerInput(zoom) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.type == PointerEventType.Scroll) {
                                    zoom.wheel(event.changes.sumOf { it.scrollDelta.y.toDouble() }.toFloat())
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        }
                    }
                    .graphicsLayer {
                        scaleX = zoom.scale
                        scaleY = zoom.scale
                        translationX = zoom.offset.x
                        translationY = zoom.offset.y
                    },
                contentAlignment = Alignment.Center,
            ) {
                // Fits the screen whichever way round it is, rather than spilling off a wide one.
                CoverImage(cover.imageUrl, contentDescription = cover.name, modifier = Modifier.padding(32.dp))
            }
            Text(
                "Scroll, pinch or use the slider to zoom · Tap to close",
                color = Color.White.copy(alpha = 0.5f),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 16.dp),
            )
            Row(
                Modifier.align(Alignment.BottomEnd).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${(zoom.scale * 100).roundToInt()}%",
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(end = 8.dp),
                )
                Slider(
                    value = zoom.scale,
                    onValueChange = zoom::zoomTo,
                    valueRange = CoverZoom.MIN_SCALE..CoverZoom.MAX_SCALE,
                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White),
                    modifier = Modifier.width(200.dp).testTag(COVER_ZOOM_SLIDER_TAG),
                )
            }
        }
    }
}

internal const val COVER_VIEWER_TAG = "cover-viewer"
internal const val COVER_ZOOM_SLIDER_TAG = "cover-zoom-slider"
