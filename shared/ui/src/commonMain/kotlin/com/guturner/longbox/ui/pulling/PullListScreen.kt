package com.guturner.longbox.ui.pulling

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.pulling.views.PullListBuilderViewModel
import com.guturner.longbox.presentation.pulling.views.PullListEdit
import com.guturner.longbox.presentation.pulling.views.PullListViewModel
import com.guturner.longbox.presentation.pulling.views.UpcScanResult
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.components.BackAndHomeButtons
import com.guturner.longbox.ui.components.CenteredMessage
import com.guturner.longbox.ui.components.CoverImage
import com.guturner.longbox.ui.components.CoverSize
import com.guturner.longbox.ui.components.MetronAttribution
import kotlinx.coroutines.launch

private val MONTH_ABBR = arrayOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun PullListScreen(
    viewModel: PullListViewModel,
    builderViewModel: PullListBuilderViewModel,
    onBack: () -> Unit,
    onGoHome: () -> Unit,
    coverSize: CoverSize,
    onCoverSizeChange: (CoverSize) -> Unit,
    /** Opens a comic's detail page (FEAT-34); long-press still opens the exclude menu. */
    onOpenComic: (ComicBookId) -> Unit = {},
) {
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
    var scanning by remember { mutableStateOf(false) }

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
                    if (platform.scanner != null) {
                        TextButton(onClick = { scanning = true }) { Text("Scan") }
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
                            HorizontalDivider()
                            CoverSize.entries.forEach { size ->
                                DropdownMenuItem(
                                    text = { Text("Covers: ${size.label}") },
                                    trailingIcon = if (coverSize == size) {
                                        { Text("✓") }
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        menuOpen = false
                                        onCoverSizeChange(size)
                                    },
                                )
                            }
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
                        LazyColumn(Modifier.fillMaxSize().weight(1f)) {
                            items(comics.value, key = { it.id.value }) { comic ->
                                val checked = comic.id in state.checkedComicIds
                                val skipped = comic.id in state.skippedComicIds
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .combinedClickable(
                                            onLongClickLabel = "Exclude from pull list",
                                            onLongClick = { menuComicId = comic.id },
                                            onClickLabel = "Open details",
                                            onClick = { onOpenComic(comic.id) },
                                        )
                                        .alpha(if (skipped) 0.4f else 1f)
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    CoverImage(
                                        comic.coverA.imageUrl,
                                        comic.displayTitle,
                                        Modifier.width(coverSize.listWidthDp.dp),
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(comic.displayTitle, style = MaterialTheme.typography.titleSmall)
                                        Text(comic.publisher.name, style = MaterialTheme.typography.labelMedium)
                                    }
                                    if (!checked) {
                                        TextButton(
                                            onClick = { toggleSkip(comic, skipped) },
                                        ) { Text(if (skipped) "Undo" else "Skip") }
                                    }
                                    if (!skipped) {
                                        Checkbox(
                                            checked = checked,
                                            onCheckedChange = { viewModel.toggleCheck(comic.id) },
                                        )
                                    }
                                    PullListComicMenu(
                                        comicBook = comic,
                                        expanded = menuComicId == comic.id,
                                        canExcludeIssue = !checked && !skipped,
                                        onDismiss = { menuComicId = null },
                                        onExcludeIssue = { toggleSkip(comic, false) },
                                        onExcludeSeries = { offerUndo(comic.series.displayName) { viewModel.excludeSeries(comic) } },
                                        onExcludePublisher = { offerUndo(comic.publisher.name) { viewModel.excludePublisher(comic) } },
                                    )
                                }
                                HorizontalDivider()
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

    if (scanning) {
        platform.scanner?.Content(
            onDetected = { mainCode, addOn ->
                val result = viewModel.checkOffByUpc(mainCode, addOn)
                when (result) {
                    UpcScanResult.CHECKED -> {
                        scope.launch { snackbar.showSnackbar("Checked off!") }
                        scanning = false
                    }

                    UpcScanResult.NOT_FOUND ->
                        scope.launch { snackbar.showSnackbar("Not on your pull list this week") }

                    UpcScanResult.NOT_READY ->
                        scope.launch { snackbar.showSnackbar("Still loading your pull list…") }
                }
                result == UpcScanResult.CHECKED
            },
            onClose = { scanning = false },
        )
    }
}
