package com.guturner.longbox.ui.collecting

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import com.guturner.longbox.domain.common.CharacterId
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.crediting.constants.ComicBookCreatorRole
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.entities.StoryArcKey
import com.guturner.longbox.presentation.collecting.views.ComicBookDetailViewModel
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.tagging.views.UserStoryArcsViewModel
import com.guturner.longbox.ui.components.BackAndHomeButtons
import com.guturner.longbox.ui.components.CenteredMessage
import com.guturner.longbox.ui.components.ComicVineAttribution
import com.guturner.longbox.ui.components.CoverImage
import com.guturner.longbox.ui.components.LinkedByHandBadge
import com.guturner.longbox.ui.components.MetronAttribution
import com.guturner.longbox.ui.components.RainbowStripe
import com.guturner.longbox.ui.sorting.MoveToContainerSheet
import com.guturner.longbox.ui.tagging.UserStoryArcSheet
import com.guturner.longbox.ui.tagging.rememberArcSheetVisibility

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComicBookDetailScreen(
    viewModel: ComicBookDetailViewModel,
    onBack: () -> Unit,
    onGoHome: () -> Unit,
    onOpenCreator: (ComicBookCreatorId) -> Unit,
    onOpenStoryArc: (StoryArcRef) -> Unit,
    onRemoveCopy: (ComicBookCollectionEntryId) -> Unit,
    containers: List<Container> = emptyList(),
    onMoveToContainer: (ComicBookCollectionEntryId, ContainerId) -> Unit = { _, _ -> },
    onRemoveFromContainer: (ComicBookCollectionEntryId) -> Unit = {},
    onCreateAndMove: (ComicBookCollectionEntryId, String, ContainerKind) -> Unit = { _, _, _ -> },
    /** The user's arcs list, to attach arcs to their copies (FEAT-33); null hides the edit button. */
    storyArcs: UserStoryArcsViewModel? = null,
    onBrowseArcs: () -> Unit = {},
    onShowArc: (StoryArcKey) -> Unit = {},
    /** Opens the library showing the comics a character is in (FEAT-49). */
    onShowCharacter: (CharacterId) -> Unit = {},
    /** Where the page was opened from, which decides the actions it offers (FEAT-34). */
    origin: ComicDetailOrigin = ComicDetailOrigin.LIBRARY,
) {
    val comic by viewModel.comicBook.collectAsStateWithLifecycle()
    val copies by viewModel.ownedCopies.collectAsStateWithLifecycle()
    val tracking by viewModel.pullListTracking.collectAsStateWithLifecycle()
    val arcDetails by viewModel.storyArcs.collectAsStateWithLifecycle()
    val alias by viewModel.alias.collectAsStateWithLifecycle()
    val aliasEditor by viewModel.aliasEditor.collectAsStateWithLifecycle()
    var moveEntry by remember { mutableStateOf<ComicBookCollectionEntryId?>(null) }
    val arcsState = storyArcs?.state?.collectAsStateWithLifecycle()?.value
    // Arcs attach to copies on this device's list; ones still in the outbox aren't on the server yet.
    val editableCopies = copies.filterNot { it.isQueuedOnDevice }.map { it.id }
    // An alias goes with the user's copies on the server, so it's set where they're managed (FEAT-48).
    val canEditAlias = viewModel.canEditAlias && origin.managesCopies && editableCopies.isNotEmpty()
    // Still open after a trip to the arcs page, with what changed there (FIX-97).
    val arcSheet = rememberArcSheetVisibility(onReturnFromArcsPage = { storyArcs?.refresh() })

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
                CoversRow(c.value, linkedByHand = copies.any { it.isLinkedByHand })
                DetailHeader(c.value, alias, onEditAlias = viewModel::editAlias.takeIf { canEditAlias })

                c.value.summary?.let { summary -> CollapsibleSection(title = "Issue Summary") { ExpandableText(summary) } }

                StoryArcsSection(
                    arcs = DetailArc.of(c.value, copies),
                    details = arcDetails,
                    onExpandArc = viewModel::loadStoryArc,
                    onOpenArc = onOpenStoryArc,
                    onShowInLibrary = onShowArc,
                    onEdit = { arcSheet.open(editableCopies) }.takeIf { storyArcs != null && origin.managesCopies && editableCopies.isNotEmpty() },
                )

                CharactersSection(c.value.characters.orEmpty(), onShowInLibrary = onShowCharacter)

                if (c.value.credits.isNotEmpty()) {
                    CollapsibleSection(title = "Credits") {
                        c.value.credits.sortedBy { credit -> credit.roles.minOfOrNull { it.ordinal } ?: Int.MAX_VALUE }.forEach { credit ->
                            Row(
                                Modifier.fillMaxWidth().clickable { onOpenCreator(credit.comicBookCreator.id) }.padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(credit.comicBookCreator.name, fontWeight = FontWeight.Medium)
                                Text(credit.roles.joinToString { it.label }, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }

                if (copies.isNotEmpty()) {
                    YourCollectionSection(copies, origin.managesCopies, onMove = { moveEntry = it }, onRemove = onRemoveCopy, onUnlink = viewModel::unlink)
                }

                tracking?.let { pullList ->
                    PullListSection(c.value, pullList, onTrackSeries = viewModel::setSeriesTracked, onTrackIssue = viewModel::setIssueTracked)
                }

                HorizontalDivider()
                MetronAttribution()
                ComicVineAttribution()
            }
        }
    }

    if (storyArcs != null && arcsState != null && arcSheet.isOpen && editableCopies.isNotEmpty()) {
        UserStoryArcSheet(
            title = if (editableCopies.size == 1) "Arcs for this copy" else "Arcs for your ${editableCopies.size} copies",
            choices = arcsState.choicesFor(editableCopies),
            busyArcIds = arcsState.busyArcIds,
            onToggle = { arc -> storyArcs.toggle(arc.id, editableCopies) },
            onNewArc = {
                arcSheet.leaveForArcsPage()
                onBrowseArcs()
            },
            onDismiss = arcSheet::close,
        )
    }

    val aliasComic = (comic as? Loadable.Ready)?.value
    aliasEditor?.let { editor ->
        if (aliasComic != null) {
            ComicBookAliasDialog(
                comic = aliasComic,
                state = editor,
                onTitleChange = viewModel::setAliasTitle,
                onIssueNumberChange = viewModel::setAliasIssueNumber,
                onSave = viewModel::saveAlias,
                onClear = viewModel::clearAlias,
                onDismiss = viewModel::closeAliasEditor,
            )
        }
    }

    // Unlinking needs the server; say so when it couldn't be reached (FIX-93).
    val message by viewModel.message.collectAsStateWithLifecycle()
    message?.let { shown ->
        AlertDialog(
            onDismissRequest = viewModel::messageShown,
            title = { Text("Couldn't unlink") },
            text = { Text(shown.text) },
            confirmButton = { TextButton(onClick = viewModel::messageShown) { Text("OK") } },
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
private fun CoversRow(
    comic: ComicBook,
    /** A copy was linked by hand, so Metron's data for this issue has a problem (FIX-93). */
    linkedByHand: Boolean = false,
) {
    var enlarged by remember { mutableStateOf<ComicBookCover?>(null) }

    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        comic.allCovers.forEach { cover ->
            Column(
                Modifier.width(180.dp).clickable { enlarged = cover },
            ) {
                Box {
                    CoverImage(cover.imageUrl, contentDescription = "${comic.displayTitle} ${cover.name}")
                    if (linkedByHand) LinkedByHandBadge(Modifier.align(Alignment.TopStart).padding(6.dp))
                }
                Text(cover.name, style = MaterialTheme.typography.labelMedium, maxLines = 2)
            }
        }
    }

    enlarged?.let { cover -> CoverViewer(cover, onClose = { enlarged = null }) }
}

private val ComicBookCreatorRole.label: String
    get() = name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
