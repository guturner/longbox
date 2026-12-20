package com.guturner.longbox.ui.collecting

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.presentation.collecting.states.LinkComicBookState
import com.guturner.longbox.presentation.collecting.states.LinkComicBookStep
import com.guturner.longbox.presentation.collecting.views.LinkComicBookViewModel
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.ui.components.CoverImage
import com.guturner.longbox.ui.components.SearchTextField

/** Test tag on each issue the scan can be linked to. */
internal const val LINK_CANDIDATE_TAG = "link-candidate"

/**
 * Links a scan Metron couldn't match to its comic by hand (FIX-93): find the series, then the issue, then pick it by
 * its cover. Says plainly that the copy keeps its scanned barcode and is marked as linked by hand.
 */
@Composable
internal fun LinkComicBookDialog(
    viewModel: LinkComicBookViewModel,
    onDismiss: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.isLinked) { if (state.isLinked) onDismiss() }
    LinkComicBookDialog(
        state = state,
        onSeriesQueryChange = viewModel::updateSeriesQuery,
        onSelectSeries = viewModel::selectSeries,
        onIssueNumberChange = viewModel::updateIssueNumber,
        onFindIssues = viewModel::findIssues,
        onLink = viewModel::link,
        onBack = viewModel::back,
        onDismiss = onDismiss,
        onRetryBarcodeMatches = viewModel::loadBarcodeMatches,
    )
}

@Composable
internal fun LinkComicBookDialog(
    state: LinkComicBookState,
    onSeriesQueryChange: (String) -> Unit,
    onSelectSeries: (ComicBookSeriesSummary) -> Unit,
    onIssueNumberChange: (String) -> Unit,
    onFindIssues: () -> Unit,
    onLink: (ComicBook) -> Unit,
    onBack: () -> Unit,
    onDismiss: () -> Unit,
    onRetryBarcodeMatches: () -> Unit = {},
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (state.step == LinkComicBookStep.SERIES) "Link to a Metron issue" else "Which issue?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (state.isPeriodical) {
                        "Metron can't tell which year ${state.scannedBarcode} is: on a newsstand comic the small code is only the " +
                            "month. Pick the issue yourself: this copy keeps the barcode you scanned and is marked as linked by hand."
                    } else {
                        "Metron didn't recognise ${state.scannedBarcode}. Pick the issue yourself: this copy keeps the barcode you " +
                            "scanned and is marked as linked by hand, and later scans of it go to the same issue."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                when (state.step) {
                    LinkComicBookStep.SERIES -> {
                        BarcodeMatches(state, onLink, onRetryBarcodeMatches)
                        SeriesStep(state, onSeriesQueryChange, onSelectSeries)
                    }

                    LinkComicBookStep.ISSUE -> IssueStep(state, onIssueNumberChange, onFindIssues, onLink)
                }
                state.error?.let { Text(it.text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {},
        dismissButton = {
            if (state.step == LinkComicBookStep.SERIES) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
            } else {
                TextButton(onClick = onBack, enabled = !state.isLinking) { Text("Back") }
            }
        },
    )
}

@Composable
private fun SeriesStep(
    state: LinkComicBookState,
    onQueryChange: (String) -> Unit,
    onSelect: (ComicBookSeriesSummary) -> Unit,
) {
    SearchTextField(value = state.seriesQuery, onValueChange = onQueryChange, placeholder = "Search titles…", modifier = Modifier.fillMaxWidth())
    val searching = state.seriesQuery.trim().length >= LinkComicBookViewModel.MIN_QUERY_LENGTH
    when (val results = state.seriesResults) {
        Loadable.Loading -> Hint("Searching…")

        is Loadable.Failed -> Hint(results.message.text)

        is Loadable.Ready -> when {
            results.value.isNotEmpty() -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                items(results.value, key = { it.id.value }) { series ->
                    Column(Modifier.fillMaxWidth().clickable { onSelect(series) }.padding(vertical = 8.dp)) {
                        Text(series.displayName, style = MaterialTheme.typography.bodyLarge)
                        Text(series.publisher.name, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            searching -> Hint("No titles match.")

            else -> Hint("Type at least ${LinkComicBookViewModel.MIN_QUERY_LENGTH} letters to search Metron.")
        }
    }
}

/**
 * A newsstand code's issues as the catalog lists them, one a year, to tap the one in hand (FIX-101). Not shown for
 * other codes; when the catalog lists none, the series search below is the way.
 */
@Composable
private fun BarcodeMatches(
    state: LinkComicBookState,
    onLink: (ComicBook) -> Unit,
    onRetry: () -> Unit,
) {
    when (val matches = state.barcodeMatches) {
        null -> Unit

        Loadable.Loading -> Hint("Looking up issues with this barcode…")

        is Loadable.Failed -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text(matches.message.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
            TextButton(onClick = onRetry) { Text("Retry") }
        }

        is Loadable.Ready -> if (matches.value.isEmpty()) {
            Hint("Metron lists no issues with this barcode. Search for the title instead.")
        } else {
            Hint("Metron lists this barcode on these issues, one a year. Tap the one in your hand, or search below.")
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                items(matches.value, key = { it.id.value }) { comic -> Candidate(comic, enabled = !state.isLinking, onLink = onLink) }
            }
        }
    }
}

@Composable
private fun IssueStep(
    state: LinkComicBookState,
    onIssueNumberChange: (String) -> Unit,
    onFind: () -> Unit,
    onLink: (ComicBook) -> Unit,
) {
    val series = state.selectedSeries ?: return
    Text(series.displayName, style = MaterialTheme.typography.titleSmall)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = state.issueNumber,
            onValueChange = onIssueNumberChange,
            singleLine = true,
            label = { Text("Issue #") },
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onFind, enabled = state.issueNumber.isNotBlank()) { Text("Find") }
    }
    when (val issues = state.issues) {
        null -> Hint("Enter the issue number, then Find.")

        Loadable.Loading -> Hint("Looking it up…")

        is Loadable.Failed -> Hint(issues.message.text)

        is Loadable.Ready -> if (issues.value.isEmpty()) {
            Hint("Metron has no #${state.issueNumber.trim()} in this series.")
        } else {
            Hint("Tap the issue that matches your copy.")
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                items(issues.value, key = { it.id.value }) { comic -> Candidate(comic, enabled = !state.isLinking, onLink = onLink) }
            }
        }
    }
    if (state.isLinking) Hint("Linking…")
}

/** One issue to link to, picked by its cover. Older books have no store date, so their cover date shows instead. */
@Composable
private fun Candidate(
    comic: ComicBook,
    enabled: Boolean,
    onLink: (ComicBook) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onLink(comic) }
            .padding(vertical = 6.dp)
            .testTag(LINK_CANDIDATE_TAG),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoverImage(comic.coverA.imageUrl, contentDescription = comic.displayTitle, modifier = Modifier.width(56.dp))
        Column {
            Text(comic.displayTitle, style = MaterialTheme.typography.bodyLarge)
            val date = comic.storeDate?.let { "In stores $it" } ?: comic.coverDate?.let { "Cover date ${coverMonth(it)}" }
            listOfNotNull(comic.title, date, comic.upc?.let { "Metron's barcode: $it" })
                .forEach { Text(it, style = MaterialTheme.typography.labelMedium) }
        }
    }
}

/** As a cover prints it: "Aug 1979". */
internal fun coverMonth(date: CalendarDate): String = "${MONTHS[date.month - 1]} ${date.year}"

private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
