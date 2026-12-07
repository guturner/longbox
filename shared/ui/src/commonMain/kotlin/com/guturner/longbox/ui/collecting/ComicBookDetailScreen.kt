package com.guturner.longbox.ui.collecting

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.crediting.constants.ComicBookCreatorRole
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.entities.StoryArcKey
import com.guturner.longbox.presentation.collecting.views.ComicBookDetailViewModel
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.tagging.views.UserStoryArcsViewModel
import com.guturner.longbox.ui.components.BackAndHomeButtons
import com.guturner.longbox.ui.components.CenteredMessage
import com.guturner.longbox.ui.components.CoverImage
import com.guturner.longbox.ui.components.MetronAttribution
import com.guturner.longbox.ui.components.RainbowStripe
import com.guturner.longbox.ui.sorting.MoveToContainerSheet
import com.guturner.longbox.ui.tagging.StoryArcChip
import com.guturner.longbox.ui.tagging.UserStoryArcSheet

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ComicBookDetailScreen(
    viewModel: ComicBookDetailViewModel,
    onBack: () -> Unit,
    onGoHome: () -> Unit,
    onOpenCreator: (ComicBookCreatorId) -> Unit,
    onOpenStoryArc: (StoryArcRef) -> Unit,
    onRemoveCopy: (ComicBookCollectionEntryId) -> Unit,
    onAddSeriesToPullList: (PullListEntry.BySeries) -> Unit = {},
    containers: List<Container> = emptyList(),
    onMoveToContainer: (ComicBookCollectionEntryId, ContainerId) -> Unit = { _, _ -> },
    onRemoveFromContainer: (ComicBookCollectionEntryId) -> Unit = {},
    onCreateAndMove: (ComicBookCollectionEntryId, String, ContainerKind) -> Unit = { _, _, _ -> },
    /** The user's arcs list, to attach arcs to a copy (FEAT-33); null hides it. */
    storyArcs: UserStoryArcsViewModel? = null,
    onBrowseArcs: () -> Unit = {},
    onShowArc: (StoryArcKey) -> Unit = {},
    /** Where the page was opened from, which decides the actions it offers (FEAT-34). */
    origin: ComicDetailOrigin = ComicDetailOrigin.LIBRARY,
) {
    val comic by viewModel.comicBook.collectAsStateWithLifecycle()
    val copies by viewModel.ownedCopies.collectAsStateWithLifecycle()
    var moveEntry by remember { mutableStateOf<ComicBookCollectionEntryId?>(null) }
    val arcsState = storyArcs?.state?.collectAsStateWithLifecycle()?.value
    var arcsEntry by remember { mutableStateOf<ComicBookCollectionEntryId?>(null) }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text((comic as? Loadable.Ready)?.value?.displayTitle ?: "") },
                    navigationIcon = { BackAndHomeButtons(onBack, onGoHome) },
                )
                RainbowStripe()
            }
        },
    ) { padding ->
        when (val c = comic) {
            Loadable.Loading -> CenteredMessage("Loading…", Modifier.padding(padding))

            is Loadable.Failed -> CenteredMessage(c.message.text, Modifier.padding(padding))

            is Loadable.Ready -> Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CoversRow(c.value)
                Header(c.value)

                if (c.value.storyArcs.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        c.value.storyArcs.forEach { arc ->
                            AssistChip(onClick = { onOpenStoryArc(arc) }, label = { Text(arc.name) })
                        }
                    }
                }

                c.value.summary?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }

                HorizontalDivider()
                Text("Creators", style = MaterialTheme.typography.titleMedium)
                c.value.credits.sortedBy { credit -> credit.roles.minOfOrNull { it.ordinal } ?: Int.MAX_VALUE }.forEach { credit ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpenCreator(credit.comicBookCreator.id) }.padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(credit.comicBookCreator.name, fontWeight = FontWeight.Medium)
                        Text(credit.roles.joinToString { it.label }, style = MaterialTheme.typography.labelMedium)
                    }
                }

                if (copies.isNotEmpty()) {
                    HorizontalDivider()
                    Text("In your collection", style = MaterialTheme.typography.titleMedium)
                    copies.forEach { copy ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                Text(copy.ownedCoverName ?: "Cover A")
                                copy.containerName?.let {
                                    Text(
                                        it,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (origin.managesCopies) {
                                Row {
                                    if (storyArcs != null && !copy.isQueuedOnDevice) TextButton(onClick = { arcsEntry = copy.id }) { Text("Arcs") }
                                    TextButton(onClick = { moveEntry = copy.id }) { Text("Move") }
                                    TextButton(onClick = { onRemoveCopy(copy.id) }) { Text("Remove") }
                                }
                            }
                        }
                        // Arcs from the user's list attached to this copy by hand (FEAT-33).
                        if (copy.userStoryArcs.isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                copy.userStoryArcs.forEach { arc -> StoryArcChip(arc.name, arc.color) { onShowArc(StoryArcKey.of(arc)) } }
                            }
                        }
                    }
                }
                HorizontalDivider()
                if (origin.offersTrackSeries) {
                    TextButton(
                        onClick = {
                            onAddSeriesToPullList(
                                PullListEntry.BySeries(
                                    comicBookSeriesId = c.value.series.id,
                                    seriesName = c.value.series.displayName,
                                    publisherName = c.value.publisher.name,
                                ),
                            )
                        },
                    ) { Text("+ Track this series on pull list") }
                }
                MetronAttribution()
            }
        }
    }

    val arcsFor = arcsEntry
    if (storyArcs != null && arcsState != null && arcsFor != null) {
        UserStoryArcSheet(
            title = "Arcs for this copy",
            choices = arcsState.choicesFor(listOf(arcsFor)),
            busyArcIds = arcsState.busyArcIds,
            onToggle = { arc -> storyArcs.toggle(arc.id, listOf(arcsFor)) },
            onCreate = { draft -> storyArcs.createAndAttach(draft, listOf(arcsFor)) },
            onManageArcs = {
                arcsEntry = null
                onBrowseArcs()
            },
            onDismiss = { arcsEntry = null },
        )
    }

    moveEntry?.let { entryId ->
        MoveToContainerSheet(
            comicBookCollectionEntryId = entryId,
            containers = containers,
            currentContainerId = copies.find { it.id == entryId }?.containerId,
            onMove = { id, containerId -> onMoveToContainer(id, containerId) },
            onRemoveFromContainer = { id -> onRemoveFromContainer(id) },
            onCreateAndMove = { name, kind -> onCreateAndMove(entryId, name, kind) },
            onDismiss = { moveEntry = null },
        )
    }
}

@Composable
private fun CoversRow(comic: ComicBook) {
    var enlarged by remember { mutableStateOf<ComicBookCover?>(null) }

    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        comic.allCovers.forEach { cover ->
            Column(
                Modifier.width(180.dp).clickable { enlarged = cover },
            ) {
                CoverImage(cover.imageUrl, contentDescription = "${comic.displayTitle} ${cover.name}")
                Text(cover.name, style = MaterialTheme.typography.labelMedium, maxLines = 2)
            }
        }
    }

    enlarged?.let { cover -> CoverViewer(cover, onClose = { enlarged = null }) }
}

@Composable
private fun Header(comic: ComicBook) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(comic.displayTitle, style = MaterialTheme.typography.headlineSmall)
        comic.title?.let { Text("\u201c$it\u201d", style = MaterialTheme.typography.titleMedium) }
        Text("${comic.publisher.name} · ${comic.series.displayName}", style = MaterialTheme.typography.bodyMedium)
        // Release (in-store) date is what collectors care about; cover date is often months later.
        comic.storeDate?.let { Text("Released $it", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium) }
        comic.coverDate?.let { Text("Cover date $it", style = MaterialTheme.typography.labelMedium) }
    }
}

private val ComicBookCreatorRole.label: String
    get() = name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
