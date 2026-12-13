package com.guturner.longbox.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/** Test tag on the badge, so tests can find it. */
internal const val LINKED_BY_HAND_TAG = "linked-by-hand"

/** Says what the badge means, for screen readers and the detail page. */
internal const val LINKED_BY_HAND_DESCRIPTION = "Linked by hand: Metron didn't recognise this barcode"

/**
 * Marks a cover whose copy was linked to its comic by hand, because Metron's data for the issue has a problem, usually
 * a mistyped or missing barcode (FIX-93). Shown in a corner of the cover, wherever the copy appears.
 */
@Composable
fun LinkedByHandBadge(modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.errorContainer)
            .padding(3.dp)
            .testTag(LINKED_BY_HAND_TAG),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.ReportProblem, contentDescription = LINKED_BY_HAND_DESCRIPTION, tint = MaterialTheme.colorScheme.onErrorContainer)
    }
}
