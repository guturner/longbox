package com.guturner.longbox.ui.tagging

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.guturner.longbox.domain.tagging.constants.UserStoryArcColor
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.ui.LongboxRainbow

/** An arc's badge colour: its rainbow colour (the enum follows the rainbow's order), or grey for none. */
internal fun storyArcColor(color: UserStoryArcColor?): Color = color?.let { LongboxRainbow[it.ordinal] } ?: NO_ARC_COLOR

private val NO_ARC_COLOR = Color(0xFFB0B4C0)

/** Most arcs named on a cover before the rest are summed up as "+N more" (FIX-75; was 5 dots in FEAT-33). */
internal const val MAX_ARC_BADGES = 3

/** The arcs named on a cover, and how many more were left out. */
internal fun badgesFor(arcs: List<UserStoryArc>): Pair<List<UserStoryArc>, Int> = arcs.take(MAX_ARC_BADGES) to (arcs.size - MAX_ARC_BADGES).coerceAtLeast(0)

/**
 * The arcs on the user's list that the comic is in, along the bottom of its cover: each one's colour and
 * name (FIX-75), a long name cut short with "…" at the cover's edge. On a dark backing so every colour and
 * name shows on every cover.
 */
@Composable
internal fun StoryArcBadges(
    arcs: List<UserStoryArc>,
    modifier: Modifier = Modifier,
) {
    if (arcs.isEmpty()) return
    val (shown, more) = badgesFor(arcs)
    Column(
        modifier
            .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
            .padding(horizontal = 5.dp, vertical = 3.dp)
            .clearAndSetSemantics { contentDescription = "In " + arcs.joinToString { it.name } },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        shown.forEach { arc ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                ArcDot(arc.color, 8.dp)
                Text(
                    arc.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    // Shrinks to the room left on the cover, so a long name ends in "…" rather than spilling over.
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }
        if (more > 0) Text("+$more more", style = MaterialTheme.typography.labelSmall, color = Color.White, maxLines = 1)
    }
}

@Composable
internal fun ArcDot(
    color: UserStoryArcColor?,
    size: Dp,
) {
    Box(Modifier.size(size).clip(CircleShape).background(storyArcColor(color)))
}

/** An arc on the detail screen, with its colour. */
@Composable
internal fun StoryArcChip(
    name: String,
    color: UserStoryArcColor?,
    onClick: () -> Unit,
) {
    AssistChip(onClick = onClick, label = { Text(name) }, leadingIcon = { ArcDot(color, 10.dp) })
}

/** Picks an arc's colour, or none. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ArcColorPicker(
    selected: UserStoryArcColor?,
    onSelect: (UserStoryArcColor?) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        (listOf<UserStoryArcColor?>(null) + UserStoryArcColor.entries).forEach { color ->
            val isSelected = color == selected
            Box(
                Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(storyArcColor(color))
                    .border(
                        if (isSelected) 3.dp else 1.dp,
                        if (isSelected) MaterialTheme.colorScheme.onSurface else Color.Black.copy(alpha = 0.2f),
                        CircleShape,
                    )
                    .clickable { onSelect(color) }
                    .semantics { contentDescription = (color?.name?.lowercase() ?: "no colour") + if (isSelected) ", chosen" else "" },
                contentAlignment = Alignment.Center,
            ) {
                if (color == null) Text("–", style = MaterialTheme.typography.labelMedium, color = Color.White)
            }
        }
    }
}
