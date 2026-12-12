package com.guturner.longbox.ui.pulling

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Badge
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.pulling.views.ComicBookReleaseWeekViewModel
import com.guturner.longbox.ui.components.BackAndHomeButtons
import com.guturner.longbox.ui.components.CenteredMessage
import com.guturner.longbox.ui.components.CoverImage
import com.guturner.longbox.ui.components.CoverSize
import com.guturner.longbox.ui.components.MetronAttribution

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReleasesScreen(
    viewModel: ComicBookReleaseWeekViewModel,
    onBack: () -> Unit,
    onGoHome: () -> Unit,
    coverSize: CoverSize,
    onCoverSizeChange: (CoverSize) -> Unit,
    /** Opens a comic's detail page (FEAT-34). */
    onOpenComic: (ComicBookId) -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val owned by viewModel.ownedComicBookIds.collectAsStateWithLifecycle()
    var sizeMenuOpen by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("New Releases · ${state.week.wednesday}") },
                navigationIcon = { BackAndHomeButtons(onBack, onGoHome) },
                actions = {
                    TextButton(onClick = viewModel::previousWeek) { Text("‹ Prev") }
                    TextButton(onClick = viewModel::nextWeek) { Text("Next ›") }
                    Box {
                        TextButton(onClick = { sizeMenuOpen = true }) { Text("Size") }
                        DropdownMenu(expanded = sizeMenuOpen, onDismissRequest = { sizeMenuOpen = false }) {
                            CoverSize.entries.forEach { size ->
                                DropdownMenuItem(
                                    text = { Text("Covers: ${size.label}") },
                                    trailingIcon = if (coverSize == size) {
                                        { Text("✓") }
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        sizeMenuOpen = false
                                        onCoverSizeChange(size)
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.availablePublishers.isNotEmpty()) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.availablePublishers.forEach { publisher ->
                        FilterChip(
                            selected = publisher in state.enabledPublishers,
                            onClick = { viewModel.togglePublisher(publisher) },
                            label = { Text(publisher) },
                        )
                    }
                }
            }

            if (state.loadingPublishers.isNotEmpty() && state.comicBooks is Loadable.Ready) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 12.dp))
                Text(
                    "Loading ${state.loadingPublishers.size} more ${if (state.loadingPublishers.size == 1) "publisher" else "publishers"}…",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
            if (state.failedPublishers.isNotEmpty() && state.loadingPublishers.isEmpty() && state.comicBooks is Loadable.Ready) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Couldn't load ${state.failedPublishers.joinToString()}.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = viewModel::retryFailedPublishers) { Text("Retry") }
                }
            }

            when (val comics = state.comicBooks) {
                Loadable.Loading -> CenteredMessage("Loading…", Modifier.weight(1f))

                is Loadable.Failed -> CenteredMessage(
                    comics.message.text + "\nNew releases need the home server.",
                    Modifier.weight(1f),
                )

                is Loadable.Ready -> if (comics.value.isEmpty() && state.loadingPublishers.isEmpty()) {
                    CenteredMessage("No releases this week from the checked publishers.", Modifier.weight(1f))
                } else {
                    // The same cover grid as All Comics (FIX-90), so a wide window fills with covers, not white space.
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = coverSize.gridMinDp.dp),
                        contentPadding = PaddingValues(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        items(comics.value, key = { it.id.value }) { comic ->
                            ReleaseTile(comic, owned = comic.id in owned, onClick = { onOpenComic(comic.id) })
                        }
                    }
                }
            }

            MetronAttribution(Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        }
    }
}

@Composable
private fun ReleaseTile(
    comic: ComicBook,
    owned: Boolean,
    onClick: () -> Unit,
) {
    Column(Modifier.clickable(onClickLabel = "Open details", onClick = onClick)) {
        CoverImage(comic.coverA.imageUrl, contentDescription = comic.displayTitle)
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 4.dp),
        ) {
            Text("#${comic.issueNumber.raw}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            if (owned) Badge(containerColor = MaterialTheme.colorScheme.primaryContainer) { Text("Owned") }
        }
        Text(
            comic.series.displayName,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(comic.publisher.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
