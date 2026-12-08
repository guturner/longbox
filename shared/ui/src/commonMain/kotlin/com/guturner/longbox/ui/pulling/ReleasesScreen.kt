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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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

            when (val comics = state.comicBooks) {
                Loadable.Loading -> CenteredMessage("Loading…", Modifier.weight(1f))

                is Loadable.Failed -> CenteredMessage(
                    comics.message.text + "\nNew releases need the home server.",
                    Modifier.weight(1f),
                )

                is Loadable.Ready -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(comics.value, key = { it.id.value }) { comic ->
                        Row(
                            Modifier.fillMaxWidth().clickable(onClickLabel = "Open details") { onOpenComic(comic.id) },
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CoverImage(comic.coverA.imageUrl, comic.displayTitle, Modifier.width(coverSize.listWidthDp.dp))
                            Column(Modifier.weight(1f)) {
                                Text(comic.displayTitle, style = MaterialTheme.typography.titleSmall)
                                Text(comic.publisher.name, style = MaterialTheme.typography.labelMedium)
                            }
                            if (comic.id in owned) Text("✓ Owned", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    item { MetronAttribution() }
                }
            }
        }
    }
}
