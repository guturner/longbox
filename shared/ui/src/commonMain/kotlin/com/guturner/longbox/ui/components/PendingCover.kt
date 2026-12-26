package com.guturner.longbox.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.ui.rainbowFor

/**
 * Where a scan without catalog data yet stands (FEAT-38), each with its own icon so they can be told apart
 * at a glance while scrolling a container.
 */
enum class PendingScanStatus(
    val icon: ImageVector,
    val label: String,
) {
    /** Scanned away from home, still in the device outbox: it uploads when the home server is reachable. */
    SAVED_OFFLINE(Icons.Filled.CloudUpload, "Saved offline"),

    /** On the server, catalog lookup queued or in progress. */
    PROCESSING(Icons.Filled.HourglassTop, "Still Processing"),

    /** On the server, its catalog lookup held until it's resumed on the Tasks screen (FEAT-52). */
    PAUSED(Icons.Filled.Pause, "Lookup paused"),

    /** The catalog has no match for the barcode, even after retries. */
    NOT_FOUND(Icons.Filled.SearchOff, "Not in catalog"),
    ;

    companion object {
        /** The status to show for [entry], or null once it has its comic and shows a cover. */
        fun of(entry: ComicBookCollectionEntry): PendingScanStatus? = when {
            entry.comicBook != null -> null
            entry.isQueuedOnDevice -> SAVED_OFFLINE
            entry.state == ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED -> NOT_FOUND
            entry.isLookupPaused -> PAUSED
            else -> PROCESSING
        }
    }
}

/** Test tag on a pending cover's status icon, so tests can tell the states apart. */
internal fun pendingStatusTag(status: PendingScanStatus) = "pending-status-${status.name}"

/**
 * Stands in for a cover until the scan has its comic: the status icon in the middle (spinning while
 * [PendingScanStatus.PROCESSING]), and the status, plus [detail] if given, along the bottom.
 */
@Composable
fun PendingCover(
    status: PendingScanStatus,
    detail: String? = null,
    colorKey: Int = 0,
    modifier: Modifier = Modifier,
) {
    val accent = rainbowFor(colorKey)
    Box(
        modifier
            .aspectRatio(COVER_ASPECT)
            .clip(RoundedCornerShape(4.dp))
            .background(accent.copy(alpha = 0.18f))
            .padding(8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(48.dp).testTag(pendingStatusTag(status)), contentAlignment = Alignment.Center) {
            if (status == PendingScanStatus.PROCESSING) CircularProgressIndicator(Modifier.fillMaxSize(), color = accent)
            Icon(
                status.icon,
                // The label below says the same, so screen readers needn't hear it twice.
                contentDescription = null,
                tint = if (status == PendingScanStatus.NOT_FOUND) MaterialTheme.colorScheme.error else accent,
                modifier = Modifier.size(28.dp),
            )
        }
        Text(
            listOfNotNull(status.label, detail).joinToString("\n"),
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}
