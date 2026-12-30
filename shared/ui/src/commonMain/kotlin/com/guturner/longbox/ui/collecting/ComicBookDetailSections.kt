package com.guturner.longbox.ui.collecting

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.guturner.longbox.domain.collecting.entities.CharacterRef
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookAlias
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.CharacterId
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.pulling.entities.PullListTracking
import com.guturner.longbox.domain.sorting.entities.StoryArcKey
import com.guturner.longbox.domain.tagging.constants.UserStoryArcColor
import com.guturner.longbox.domain.tagging.entities.UserStoryArcRef
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.ui.components.LinkedByHandBadge
import com.guturner.longbox.ui.tagging.ArcDot

// The comic detail page's parts (FEAT-45), kept apart from the screen so each can be shown and tested alone.

internal const val DETAIL_SUMMARY_TAG = "detail-summary"
internal const val DETAIL_SHOW_MORE_TAG = "detail-show-more"
internal const val DETAIL_EDIT_ARCS_TAG = "detail-edit-arcs"
internal const val DETAIL_EDIT_ALIAS_TAG = "detail-edit-alias"
internal const val DETAIL_ALIAS_TAG = "detail-alias"
internal const val DETAIL_CHARACTERS_TAG = "detail-characters"
internal const val DETAIL_TRACK_SERIES_TAG = "detail-track-series"
internal const val DETAIL_TRACK_ISSUE_TAG = "detail-track-issue"

/** Summaries longer than this many lines are cut, with "Show more". */
internal const val SUMMARY_PREVIEW_LINES = 6

/**
 * Title, story title, "Publisher · year", and the dates as badges. The user's [alias] for the issue shows under the
 * title (FEAT-48), and [onEditAlias], when given, puts a pencil beside it to change the alias.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DetailHeader(
    comic: ComicBook,
    alias: ComicBookAlias = ComicBookAlias.NONE,
    onEditAlias: (() -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(comic.displayTitle, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            onEditAlias?.let { edit ->
                IconButton(onClick = edit, modifier = Modifier.testTag(DETAIL_EDIT_ALIAS_TAG)) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit alias")
                }
            }
        }
        if (!alias.isEmpty) {
            Text(
                "Alias: ${alias.title ?: comic.series.name} #${alias.issueNumber ?: comic.issueNumber.raw}",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag(DETAIL_ALIAS_TAG),
            )
        }
        comic.title?.let { Text("“$it”", style = MaterialTheme.typography.titleMedium) }
        Text(comic.publisher.name, style = MaterialTheme.typography.bodyMedium)
        val dates = listOfNotNull(comic.storeDate?.let { "Released $it" }, comic.coverDate?.let { "Cover $it" })
        if (dates.isNotEmpty()) {
            // Release (in-store) date is what collectors care about; the cover date is often months later.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { dates.forEach { DateBadge(it) } }
        }
    }
}

/** A label that looks like a chip but does nothing when tapped. */
@Composable
internal fun DateBadge(text: String) {
    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.secondaryContainer) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/**
 * A titled part of the page that folds away. The header toggles it; [action] (such as an edit button) sits beside
 * the title and works without unfolding it.
 */
@Composable
internal fun CollapsibleSection(
    title: String,
    initiallyExpanded: Boolean = true,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by rememberSaveable(title) { mutableStateOf(initiallyExpanded) }
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider()
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = if (expanded) "Collapse" else "Expand") { expanded = !expanded }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            action?.invoke()
            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
        }
        if (expanded) Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
    }
}

/**
 * Who appears in the issue (FEAT-49), folded away to start since a crossover's cast runs long. Each one opens the
 * library showing the comics they're in. Nothing shows for an issue with no characters, or none looked up yet.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CharactersSection(
    characters: List<CharacterRef>,
    onShowInLibrary: (CharacterId) -> Unit,
) {
    if (characters.isEmpty()) return
    CollapsibleSection(title = "Characters (${characters.size})", initiallyExpanded = false) {
        Text(
            "Tap one to see the comics they're in.",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            Modifier.testTag(DETAIL_CHARACTERS_TAG),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            characters.forEach { character ->
                SuggestionChip(onClick = { onShowInLibrary(character.id) }, label = { Text(character.name) })
            }
        }
    }
}

/** A summary cut to [SUMMARY_PREVIEW_LINES] lines, with "Show more" when there's more. */
@Composable
internal fun ExpandableText(text: String) {
    var showAll by rememberSaveable(text) { mutableStateOf(false) }
    var cut by remember(text) { mutableStateOf(false) }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = if (showAll) Int.MAX_VALUE else SUMMARY_PREVIEW_LINES,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { layout -> if (!showAll) cut = layout.hasVisualOverflow },
        modifier = Modifier.testTag(DETAIL_SUMMARY_TAG),
    )
    if (cut || showAll) {
        TextButton(onClick = { showAll = !showAll }, modifier = Modifier.testTag(DETAIL_SHOW_MORE_TAG)) { Text(if (showAll) "Show less" else "Show more") }
    }
}

/** One arc on the page: from the catalog ([catalogId] set), or one of the user's own. */
internal data class DetailArc(
    val name: String,
    val catalogId: StoryArcId?,
    val color: UserStoryArcColor?,
    val key: StoryArcKey,
) {
    companion object {
        /**
         * The comic's catalog arcs, then the user's arcs attached to their copies. A user's arc saved from the
         * catalog shows once, with its colour, where the catalog lists it.
         */
        fun of(
            comic: ComicBook,
            copies: List<ComicBookCollectionEntry>,
        ): List<DetailArc> {
            val attached: List<UserStoryArcRef> = copies.flatMap { it.userStoryArcs }.distinctBy { it.id }
            val catalog = comic.storyArcs.map { arc ->
                val saved = attached.firstOrNull { it.catalogId == arc.id }
                DetailArc(arc.name, arc.id, saved?.color, StoryArcKey.Catalog(arc.id))
            }
            val own = attached.filter { mine -> comic.storyArcs.none { it.id == mine.catalogId } }
                .map { DetailArc(it.name, it.catalogId, it.color, StoryArcKey.of(it)) }
            return catalog + own
        }
    }
}

/**
 * Story arcs, folded away until opened. Each arc opens by name to show what it's about, loaded when opened; [onEdit]
 * (attaching the user's arcs to their copies) is beside the title.
 */
@Composable
internal fun StoryArcsSection(
    arcs: List<DetailArc>,
    details: Map<StoryArcId, Loadable<StoryArc>>,
    onExpandArc: (StoryArcId) -> Unit,
    onOpenArc: (StoryArcRef) -> Unit,
    onShowInLibrary: (StoryArcKey) -> Unit,
    onEdit: (() -> Unit)?,
) {
    CollapsibleSection(
        title = if (arcs.isEmpty()) "Story Arcs" else "Story Arcs (${arcs.size})",
        initiallyExpanded = false,
        action = onEdit?.let { edit ->
            {
                IconButton(onClick = edit, modifier = Modifier.testTag(DETAIL_EDIT_ARCS_TAG)) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit arcs")
                }
            }
        },
    ) {
        if (arcs.isEmpty()) Text("No story arcs.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        arcs.forEach { arc -> ArcRow(arc, arc.catalogId?.let { details[it] }, onExpandArc, onOpenArc, onShowInLibrary) }
    }
}

@Composable
private fun ArcRow(
    arc: DetailArc,
    detail: Loadable<StoryArc>?,
    onExpandArc: (StoryArcId) -> Unit,
    onOpenArc: (StoryArcRef) -> Unit,
    onShowInLibrary: (StoryArcKey) -> Unit,
) {
    var open by rememberSaveable(arc.key.toString()) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) {
                open = !open
                if (open) arc.catalogId?.let(onExpandArc)
            }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ArcDot(arc.color, 10.dp)
            Text(arc.name, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
        }
        if (open) {
            Column(Modifier.padding(start = 18.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val description = when {
                    arc.catalogId == null -> "One of your own arcs."
                    detail is Loadable.Ready -> detail.value.description ?: "No description yet."
                    detail is Loadable.Failed -> detail.message.text
                    else -> "Loading…"
                }
                Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row {
                    arc.catalogId?.let { id -> TextButton(onClick = { onOpenArc(StoryArcRef(id, arc.name)) }) { Text("Open arc") } }
                    TextButton(onClick = { onShowInLibrary(arc.key) }) { Text("Show in library") }
                }
            }
        }
    }
}

/**
 * The copies the user owns, each with Move and Remove when [managesCopies]. A copy linked by hand says so, with the
 * barcode scanned beside Metron's, and can be unlinked (FIX-93).
 */
@Composable
internal fun YourCollectionSection(
    copies: List<ComicBookCollectionEntry>,
    managesCopies: Boolean,
    onMove: (ComicBookCollectionEntryId) -> Unit,
    onRemove: (ComicBookCollectionEntryId) -> Unit,
    onUnlink: ((ComicBookCollectionEntry) -> Unit)? = null,
) {
    CollapsibleSection(title = "Your Collection") {
        copies.forEach { copy ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(copy.ownedCoverName ?: "Cover A")
                    copy.containerName?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                if (managesCopies) {
                    Row {
                        TextButton(onClick = { onMove(copy.id) }) { Text("Move") }
                        TextButton(onClick = { onRemove(copy.id) }) { Text("Remove") }
                    }
                }
            }
            if (copy.isLinkedByHand) LinkedByHandNotice(copy, onUnlink)
        }
    }
}

/** Why a copy carries the linked-by-hand badge: Metron's data for the issue has a problem (FIX-93). */
@Composable
private fun LinkedByHandNotice(
    copy: ComicBookCollectionEntry,
    onUnlink: ((ComicBookCollectionEntry) -> Unit)?,
) {
    Row(
        Modifier.fillMaxWidth().testTag(DETAIL_LINKED_BY_HAND_TAG),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        LinkedByHandBadge()
        Column(Modifier.weight(1f)) {
            Text("Linked by hand", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
            Text(
                "Metron didn't recognise this copy's barcode, so you chose the issue. Its data needs fixing on Metron.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("Scanned: ${copy.scannedBarcode ?: "no barcode"}", style = MaterialTheme.typography.labelSmall)
            Text("Metron lists: ${copy.comicBook?.upc ?: "no barcode"}", style = MaterialTheme.typography.labelSmall)
            onUnlink?.let { unlink -> TextButton(onClick = { unlink(copy) }) { Text("Unlink") } }
        }
    }
}

/** Test tag on the linked-by-hand notice under a copy. */
internal const val DETAIL_LINKED_BY_HAND_TAG = "detail-linked-by-hand"

/** Switches for following this issue's series, or just this issue, on the pull list. */
@Composable
internal fun PullListSection(
    comic: ComicBook,
    tracking: PullListTracking,
    onTrackSeries: (Boolean) -> Unit,
    onTrackIssue: (Boolean) -> Unit,
) {
    CollapsibleSection(title = "Pull List") {
        ToggleRow("Track ${comic.series.displayName}", tracking.tracksSeries, DETAIL_TRACK_SERIES_TAG, onTrackSeries)
        ToggleRow("Track just #${comic.issueNumber.raw}", tracking.tracksIssue, DETAIL_TRACK_ISSUE_TAG, onTrackIssue)
        tracking.alsoCoveredBy?.let { entry ->
            Text(
                "Already on your pull list through ${entry.displayName}.",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    tag: String,
    onChange: (Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.testTag(tag))
    }
}
