package com.guturner.longbox.ui.pulling

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.pulling.views.PullListBuilderViewModel
import com.guturner.longbox.presentation.pulling.views.PullListEdit
import com.guturner.longbox.presentation.pulling.views.PullListViewModel
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.components.BackAndHomeButtons
import com.guturner.longbox.ui.components.COVER_ASPECT
import com.guturner.longbox.ui.components.CenteredMessage
import com.guturner.longbox.ui.components.CoverImage
import com.guturner.longbox.ui.components.MetronAttribution
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.grid.items as gridItems

private val MONTH_ABBR = arrayOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun PullListScreen(
    viewModel: PullListViewModel,
    builderViewModel: PullListBuilderViewModel,
    onBack: () -> Unit,
    onGoHome: () -> Unit,
    /** Opens the pull list scanner (FIX-87); null on platforms without a camera. */
    onScan: (() -> Unit)?,
    /** Opens a comic's detail page (FEAT-34); long-press still opens the exclude menu. */
    onOpenComic: (ComicBookId) -> Unit = {},
    /** The marketplace's name for "Find on eBay" in the long-press menu (FEAT-42); null leaves the item out. */
    marketplaceName: String? = null,
    /** The link Find on eBay opens: the first preferred seller with the issue, or every seller. */
    findOnMarketplace: (suspend (ComicBook) -> String)? = null,
) {
    val uriHandler = LocalUriHandler.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val builderState by builderViewModel.state.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }
    var building by remember { mutableStateOf(false) }
    val startBuilding = {
        builderViewModel.start()
        building = true
    }
    var menuOpen by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val platform = LocalPlatform.current
    // Fixed rather than the Covers setting (FIX-87): pull list covers are for spotting books on a shop's rack.
    val coverWidth = if (platform.isCompactLayout) PULL_LIST_COVER_WIDTH_COMPACT else PULL_LIST_COVER_WIDTH

    var menuComicId by remember { mutableStateOf<ComicBookId?>(null) }

    fun toggleSkip(
        comic: ComicBook,
        skipped: Boolean,
    ) {
        viewModel.toggleSkip(comic.id)
        if (!skipped) {
            scope.launch {
                val result = snackbar.showSnackbar(
                    message = "Skipped \"${comic.displayTitle}\"",
                    actionLabel = "Undo",
                )
                if (result == SnackbarResult.ActionPerformed) {
                    viewModel.toggleSkip(comic.id)
                }
            }
        } else {
            // Inline Undo: dismiss the pending snackbar to prevent double-toggle
            snackbar.currentSnackbarData?.dismiss()
        }
    }

    /** Applies a pull list edit, then offers to undo it. */
    fun offerUndo(
        excluded: String,
        edit: suspend () -> PullListEdit?,
    ) {
        scope.launch {
            val applied = edit() ?: return@launch
            val result = snackbar.showSnackbar(message = "No longer pulling $excluded", actionLabel = "Undo")
            if (result == SnackbarResult.ActionPerformed) viewModel.undo(applied)
        }
    }

    val wed = state.week.wednesday
    val dateLabel = "${MONTH_ABBR[wed.month - 1]} ${wed.day}"

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (platform.isCompactLayout) {
                        // Android: two-line title to avoid crowding the action buttons.
                        Column {
                            Text("Pull List", style = MaterialTheme.typography.titleMedium)
                            Text(dateLabel, style = MaterialTheme.typography.labelSmall)
                        }
                    } else {
                        Text("Pull List · $dateLabel")
                    }
                },
                navigationIcon = { BackAndHomeButtons(onBack, onGoHome) },
                actions = {
                    TextButton(onClick = viewModel::previousWeek) { Text("‹") }
                    TextButton(onClick = viewModel::nextWeek) { Text("›") }
                    if (onScan != null && state.hasComicBooks) {
                        TextButton(onClick = onScan) { Text("Scan") }
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.Menu, contentDescription = "Menu") }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Edit") },
                                onClick = {
                                    menuOpen = false
                                    editing = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Refresh") },
                                onClick = {
                                    menuOpen = false
                                    viewModel.refresh()
                                },
                            )
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            when (val comics = state.comicBooks) {
                Loadable.Loading -> CenteredMessage("Loading…", Modifier.weight(1f))

                is Loadable.Failed -> CenteredMessage(
                    "${comics.message.text}\nNew releases need the home server.",
                    Modifier.weight(1f),
                )

                is Loadable.Ready -> {
                    if (comics.value.isEmpty() && state.entries.isEmpty()) {
                        CenteredMessage(
                            "Your pull list is empty.\nOpen the menu and choose Edit to add the publishers and titles you buy each week.",
                            Modifier.weight(1f),
                        )
                    } else if (comics.value.isEmpty()) {
                        CenteredMessage(
                            "No releases this week for your pull list publishers.",
                            Modifier.weight(1f),
                        )
                    } else {
                        val comicRow: @Composable (ComicBook) -> Unit = { comic ->
                            PullListComicRow(
                                comic = comic,
                                checked = comic.id in state.checkedComicIds,
                                skipped = comic.id in state.skippedComicIds,
                                coverWidth = coverWidth,
                                menuOpen = menuComicId == comic.id,
                                onOpenMenu = { menuComicId = comic.id },
                                onCloseMenu = { menuComicId = null },
                                onOpenComic = { onOpenComic(comic.id) },
                                onToggleCheck = { viewModel.toggleCheck(comic.id) },
                                onToggleSkip = { skipped -> toggleSkip(comic, skipped) },
                                onExcludeSeries = { offerUndo(comic.series.displayName) { viewModel.excludeSeries(comic) } },
                                onExcludePublisher = { offerUndo(comic.publisher.name) { viewModel.excludePublisher(comic) } },
                                marketplaceName = marketplaceName,
                                onFindOnMarketplace = findOnMarketplace?.let { find ->
                                    {
                                        scope.launch {
                                            // Asking which preferred seller has it is usually quick; say so if it isn't.
                                            val notice = launch {
                                                delay(SLOW_LOOKUP_MILLIS)
                                                snackbar.showSnackbar("Checking your preferred sellers on $marketplaceName…")
                                            }
                                            val link = find(comic)
                                            notice.cancel()
                                            uriHandler.openUri(link)
                                        }
                                    }
                                },
                            )
                        }
                        if (platform.isCompactLayout) {
                            LazyColumn(Modifier.fillMaxSize().weight(1f)) {
                                items(comics.value, key = { it.id.value }) { comic ->
                                    comicRow(comic)
                                    HorizontalDivider()
                                }
                            }
                        } else {
                            // Desktop and web (FIX-90): a full-width row left most of a wide window empty beside each cover,
                            // so lay the same rows out as a grid of cards that fills the width.
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(minSize = PULL_LIST_WIDE_CELL_MIN_WIDTH),
                                contentPadding = PaddingValues(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxSize().weight(1f),
                            ) {
                                gridItems(comics.value, key = { it.id.value }) { comic ->
                                    OutlinedCard { comicRow(comic) }
                                }
                            }
                        }
                    }
                }
            }

            MetronAttribution(Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        }
    }

    if (editing) {
        PullListEditor(
            entries = state.entries,
            onAdd = startBuilding,
            onRemove = viewModel::remove,
            onIncludeAgain = viewModel::includeAgain,
            onClose = { editing = false },
        )
    }

    if (building) {
        PullListBuilderDialog(
            state = builderState,
            actions = builderViewModel.actions(),
            onDismiss = { building = false },
        )
    }
}

/** One pull list issue: cover, title, and the check/Skip controls; long-press opens the exclude menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PullListComicRow(
    comic: ComicBook,
    checked: Boolean,
    skipped: Boolean,
    coverWidth: Dp,
    menuOpen: Boolean,
    onOpenMenu: () -> Unit,
    onCloseMenu: () -> Unit,
    onOpenComic: () -> Unit,
    onToggleCheck: () -> Unit,
    /** Called with whether the issue is currently skipped. */
    onToggleSkip: (Boolean) -> Unit,
    onExcludeSeries: () -> Unit,
    onExcludePublisher: () -> Unit,
    marketplaceName: String?,
    onFindOnMarketplace: (() -> Unit)?,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(
                onLongClickLabel = "Exclude from pull list",
                onLongClick = onOpenMenu,
                onClickLabel = "Open details",
                onClick = onOpenComic,
            )
            .alpha(if (skipped) 0.4f else 1f)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverImage(
            comic.coverA.imageUrl,
            comic.displayTitle,
            Modifier.width(coverWidth),
        )
        // As tall as the cover: series, issue and publisher at the top, then the checkbox and Skip
        // centered in the bottom third, where a thumb finds them.
        Column(Modifier.weight(1f).height(coverWidth / COVER_ASPECT).padding(top = 4.dp)) {
            Column(Modifier.weight(2f).fillMaxWidth()) {
                Text(
                    comic.series.name,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Text("#${comic.issueNumber.raw}", style = MaterialTheme.typography.titleLarge)
                Text(
                    comic.publisher.name,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Row(
                Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!skipped) {
                    Checkbox(checked = checked, onCheckedChange = { onToggleCheck() })
                }
                if (!checked) {
                    TextButton(onClick = { onToggleSkip(skipped) }) { Text(if (skipped) "Undo" else "Skip") }
                }
            }
        }
        PullListComicMenu(
            comicBook = comic,
            expanded = menuOpen,
            canExcludeIssue = !checked && !skipped,
            onDismiss = onCloseMenu,
            onExcludeIssue = { onToggleSkip(false) },
            onExcludeSeries = onExcludeSeries,
            onExcludePublisher = onExcludePublisher,
            marketplaceName = marketplaceName,
            onFindOnMarketplace = onFindOnMarketplace,
        )
    }
}

/**
 * Pull list cover widths, independent of the Covers setting (FIX-87): big enough to make a cover out at a glance
 * down at the phone in the shop.
 */
internal val PULL_LIST_COVER_WIDTH = 320.dp

/** How long Find on eBay waits on the preferred seller lookup before saying it's checking. */
private const val SLOW_LOOKUP_MILLIS = 400L
internal val PULL_LIST_COVER_WIDTH_COMPACT = 208.dp

/** Narrowest pull list card on desktop and web: the cover plus room for the title and controls beside it. */
private val PULL_LIST_WIDE_CELL_MIN_WIDTH = PULL_LIST_COVER_WIDTH + 260.dp
