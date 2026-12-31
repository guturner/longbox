package com.guturner.longbox.ui.scanning

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.scanning.constants.ScanMode
import com.guturner.longbox.presentation.scanning.states.ComicOwnership
import com.guturner.longbox.presentation.scanning.states.DuplicateComic
import com.guturner.longbox.presentation.scanning.states.ManualCatalogLookupState
import com.guturner.longbox.presentation.scanning.states.ScanState
import com.guturner.longbox.presentation.scanning.views.ManualCatalogLookupViewModel
import com.guturner.longbox.presentation.scanning.views.ScanViewModel
import com.guturner.longbox.ui.components.IssueCandidate

/** The Manual Lookup dialog's width: room for "Add to Collection" and "Already In Collection?" side by side. */
internal val MANUAL_LOOKUP_WIDTH = 440.dp

/** What the comic in hand has to look it up by (FEAT-55): a barcode, or, without one, its title. */
private enum class LookupBy(val label: String) {
    UPC("UPC"),
    TITLE("Title"),
}

/**
 * Lookup by typing, for platforms without a camera (Windows, web), damaged barcodes, and comics with no barcode at all
 * (FEAT-55): by UPC, with [scan], or by publisher, title and issue number, with [catalogLookup]. Same two modes as the
 * camera, whichever it is.
 */
@Composable
fun ManualLookupDialog(
    scan: ScanViewModel,
    catalogLookup: ManualCatalogLookupViewModel,
    onDismiss: () -> Unit,
) {
    val scanState by scan.state.collectAsStateWithLifecycle()
    val lookupState by catalogLookup.state.collectAsStateWithLifecycle()
    var lookupBy by remember { mutableStateOf(LookupBy.UPC) }
    var upc by remember { mutableStateOf("") }
    var addOn by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        // Wide enough for both mode buttons on one line (FEAT-35); a narrower screen still caps it. The fields fill
        // it, so they're the same length and end where the buttons do (#234).
        modifier = Modifier.width(MANUAL_LOOKUP_WIDTH),
        title = { Text("Manual Lookup") },
        confirmButton = {
            when (lookupBy) {
                LookupBy.UPC -> Button(onClick = { scan.onDetected(upc.trim(), addOn.trim().ifEmpty { null }) }) {
                    Text(if (scanState.mode == ScanMode.ADD) "Add" else "Check")
                }

                // Checking reads the same as it does by UPC (FIX-105).
                LookupBy.TITLE -> Button(onClick = catalogLookup::findIssues, enabled = lookupState.canFind) {
                    Text(if (scanState.mode == ScanMode.ADD) "Find" else "Check")
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LookupByToggle(lookupBy, onLookupBy = { lookupBy = it })
                ModeToggle(
                    scanState.mode,
                    onMode = {
                        scan.setMode(it)
                        catalogLookup.clearAnswer()
                    },
                )
                when (lookupBy) {
                    LookupBy.UPC -> UpcFields(upc, { upc = it }, addOn, { addOn = it }, scanState, onAddChecked = scan::addCheckedComic)
                    LookupBy.TITLE -> CatalogFields(lookupState, scanState.mode, catalogLookup)
                }
            }
        },
    )

    scanState.duplicatePending?.let { dup ->
        DuplicateDialog(dup, onConfirm = scan::confirmAddCopy, onMove = scan::confirmMoveToContainer, onDismiss = scan::dismissDuplicate)
    }
    lookupState.duplicatePending?.let { AnotherCopyDialog(it, onConfirm = catalogLookup::confirmAddCopy, onDismiss = catalogLookup::dismissDuplicate) }
}

@Composable
private fun LookupByToggle(
    lookupBy: LookupBy,
    onLookupBy: (LookupBy) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        LookupBy.entries.forEachIndexed { index, option ->
            SegmentedButton(
                selected = lookupBy == option,
                onClick = { onLookupBy(option) },
                shape = SegmentedButtonDefaults.itemShape(index, LookupBy.entries.size),
            ) { Text(option.label) }
        }
    }
}

@Composable
private fun UpcFields(
    upc: String,
    onUpc: (String) -> Unit,
    addOn: String,
    onAddOn: (String) -> Unit,
    state: ScanState,
    onAddChecked: () -> Unit,
) {
    OutlinedTextField(
        upc,
        { onUpc(it.filter(Char::isDigit).take(17)) },
        label = { Text("UPC (11 or 12 digits)") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        addOn,
        { onAddOn(it.filter(Char::isDigit).take(5)) },
        label = { Text("2- or 5-digit Code") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
    if (state.mode == ScanMode.CHECK) {
        state.ownership?.let { OwnershipResult(it, onAddChecked) }
    } else {
        state.recent.firstOrNull()?.let { Text(it.message.text) }
    }
}

/** The Title side: publisher and title are picked from the catalog's as they're typed, then the issue by its cover. */
@Composable
private fun ColumnScope.CatalogFields(
    state: ManualCatalogLookupState,
    mode: ScanMode,
    lookup: ManualCatalogLookupViewModel,
) {
    OutlinedTextField(
        state.publisherQuery,
        lookup::updatePublisher,
        label = { Text("Publisher (optional)") },
        singleLine = true,
        supportingText = if (state.publisherQuery.isNotBlank() && state.selectedPublisher == null) {
            { Text("Pick one to see only its titles.") }
        } else {
            null
        },
        modifier = Modifier.fillMaxWidth(),
    )
    Suggestions(
        state.publishers,
        hasSearched = state.publisherQuery.isSearchable() && state.selectedPublisher == null,
        nothingFound = "No publishers match.",
        key = { it.id.value },
    ) { publisher ->
        Suggestion(publisher.name, detail = null, onClick = { lookup.selectPublisher(publisher) })
    }
    OutlinedTextField(
        state.titleQuery,
        lookup::updateTitle,
        label = { Text("Title") },
        singleLine = true,
        supportingText = if (state.titleQuery.isNotBlank() && state.selectedSeries == null) {
            { Text("Pick the series from the list.") }
        } else {
            null
        },
        modifier = Modifier.fillMaxWidth(),
    )
    Suggestions(
        state.series,
        hasSearched = state.titleQuery.isSearchable() && state.selectedSeries == null,
        nothingFound = "No titles match.",
        key = { it.id.value },
    ) { series ->
        Suggestion(series.displayName, series.publisher.name, onClick = { lookup.selectSeries(series) })
    }
    OutlinedTextField(
        state.issueNumber,
        lookup::updateIssueNumber,
        label = { Text("Issue #") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { lookup.findIssues() }),
        modifier = Modifier.fillMaxWidth(),
    )
    when (val issues = state.issues) {
        null -> Unit

        Loadable.Loading -> Hint("Looking it up…")

        is Loadable.Failed -> Text(issues.message.text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)

        is Loadable.Ready -> {
            Hint(
                when {
                    issues.value.isEmpty() -> "The catalog has no #${state.issueNumber.trim()} in this series."
                    mode == ScanMode.ADD -> "Tap the issue to add it."
                    else -> "Tap the issue to check for it."
                },
            )
            issues.value.forEach { comic -> IssueCandidate(comic, enabled = !state.isAdding, onPick = { lookup.choose(it, mode) }) }
        }
    }
    if (state.isAdding) Hint("Adding…")
    state.ownership?.let { ComicOwnershipResult(it, canAdd = !state.isAdding, onAdd = lookup::addCheckedComic) }
    state.message?.let { Text(it.text, color = if (it.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) }
}

private fun String.isSearchable() = trim().length >= ManualCatalogLookupViewModel.MIN_QUERY_LENGTH

/** What the catalog has for what's being typed above it; nothing once one is picked. */
@Composable
private fun <T> Suggestions(
    found: Loadable<List<T>>,
    hasSearched: Boolean,
    nothingFound: String,
    key: (T) -> Any,
    row: @Composable (T) -> Unit,
) {
    when (found) {
        Loadable.Loading -> Hint("Searching…")

        is Loadable.Failed -> Text(found.message.text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)

        is Loadable.Ready -> if (found.value.isNotEmpty()) {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 200.dp)) { items(found.value, key = key) { row(it) } }
        } else if (hasSearched) {
            Hint(nothingFound)
        }
    }
}

@Composable
private fun Suggestion(
    name: String,
    detail: String?,
    onClick: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp)) {
        Text(name, style = MaterialTheme.typography.bodyLarge)
        detail?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** [OwnershipResult] for a comic known by the catalog rather than a barcode. */
@Composable
private fun ComicOwnershipResult(
    ownership: ComicOwnership,
    canAdd: Boolean,
    onAdd: () -> Unit,
) {
    val isOwned = ownership.copyCount > 0
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isOwned) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                when {
                    ownership.isJustAdded -> "Added to your library"
                    isOwned -> "You own this"
                    else -> "Not in your library"
                },
                style = MaterialTheme.typography.titleLarge,
            )
            val copies = if (ownership.copyCount > 1) " · ${ownership.copyCount} copies" else ""
            Text(ownership.comicBook.displayTitle + copies, style = MaterialTheme.typography.bodyMedium)
            if (!isOwned) Button(onClick = onAdd, enabled = canAdd) { Text("I bought it: add to collection") }
        }
    }
}

@Composable
private fun AnotherCopyDialog(
    duplicate: DuplicateComic,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Already in your library") },
        text = {
            val copies = if (duplicate.copyCount == 1) "copy" else "copies"
            Text("You have ${duplicate.copyCount} $copies of \"${duplicate.comicBook.displayTitle}\". Add another copy?")
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Add copy") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Skip") } },
    )
}
