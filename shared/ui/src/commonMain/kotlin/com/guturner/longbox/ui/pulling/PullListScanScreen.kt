package com.guturner.longbox.ui.pulling

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.scanning.constants.ComicBookBarcodeFormat
import com.guturner.longbox.presentation.pulling.states.PullListScanItem
import com.guturner.longbox.presentation.pulling.states.PullListScanState
import com.guturner.longbox.presentation.pulling.views.PullListViewModel
import com.guturner.longbox.presentation.pulling.views.QueuedScanOutcome
import com.guturner.longbox.presentation.pulling.views.UpcScanResult
import com.guturner.longbox.ui.ScannerContent
import com.guturner.longbox.ui.components.CoverImage
import com.guturner.longbox.ui.scanning.BarcodeFormatPicker

/** Same red and green as the camera's barcode hints, so "still to find" and "found" read the same everywhere. */
internal val PULL_LIST_UPC_PENDING = Color(0xFFE53935)
internal val PULL_LIST_UPC_SCANNED = Color(0xFF43A047)

private val SCAN_COVER_WIDTH = 64.dp

/**
 * Scanning the pull list at the shop (FIX-87): the camera above, and below it every comic not yet checked off,
 * its UPC in red until it's scanned, then green. Each scan checks its comic off at once, so leaving at any point
 * (Done, or back) keeps everything scanned so far.
 */
@Composable
internal fun PullListScanScreen(
    viewModel: PullListViewModel,
    scanner: ScannerContent,
    onClose: () -> Unit,
) {
    val session by viewModel.scanState.collectAsStateWithLifecycle()
    var message by remember { mutableStateOf<String?>(null) }
    val haptics = LocalHapticFeedback.current

    DisposableEffect(viewModel) {
        viewModel.startScanSession()
        onDispose { viewModel.endScanSession() }
    }

    // A read queued while UPCs loaded (FIX-100) gets its "added" buzz when it's matched, since the camera's
    // buzz for it only marked the barcode as read.
    LaunchedEffect(viewModel) {
        viewModel.queuedScanOutcomes.collect { outcome ->
            message = outcome.message()
            if (outcome is QueuedScanOutcome.CheckedOff) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    var format by remember { mutableStateOf(ComicBookBarcodeFormat.DEFAULT) }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            scanner.Content(
                format = format,
                onDetected = { mainCode, addOn ->
                    val result = viewModel.checkOffByUpc(mainCode, addOn)
                    message = result.message()
                    result == UpcScanResult.CHECKED
                },
                onClose = onClose,
            )
        }
        BarcodeFormatPicker(format, onFormat = { format = it }, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 8.dp))
        PullListScanList(
            session = session,
            message = message,
            onDone = onClose,
            onRetryLookup = viewModel::retryUpcLookup,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
    }
}

/** What to tell the user after a barcode is read. */
internal fun UpcScanResult.message(): String = when (this) {
    UpcScanResult.CHECKED -> "Checked off!"
    UpcScanResult.ALREADY_SCANNED -> "Already scanned"
    UpcScanResult.NOT_FOUND -> "Not on your pull list this week"
    UpcScanResult.QUEUED -> "Got it! It'll be checked off once its UPC loads"
    UpcScanResult.NOT_READY -> "Couldn't load your pull list"
}

/** What to tell the user once a queued read is settled. */
internal fun QueuedScanOutcome.message(): String = when (this) {
    is QueuedScanOutcome.CheckedOff -> "Checked off ${comicBook.displayTitle}!"
    QueuedScanOutcome.NotFound -> "A comic you scanned earlier isn't on your pull list this week"
}

/** The scanner's list half: progress, the last scan's result, and every comic to find. */
@Composable
internal fun PullListScanList(
    session: PullListScanState?,
    message: String?,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    onRetryLookup: (ComicBookId) -> Unit = {},
) {
    Column(modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                when {
                    session == null -> "Loading your pull list…"
                    session.items.isEmpty() -> "Everything on this week's pull list is checked off."
                    else -> "${session.scannedCount} of ${session.items.size} scanned"
                },
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDone) { Text("Done") }
        }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        session?.pendingScans?.size?.takeIf { it > 0 }?.let { waiting ->
            Text(
                if (waiting == 1) "1 scan waiting for UPCs to load" else "$waiting scans waiting for UPCs to load",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            items(session?.items.orEmpty(), key = { it.comicBook.id.value }) { item ->
                PullListScanRow(item, onRetryLookup = { onRetryLookup(item.comicBook.id) })
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun PullListScanRow(
    item: PullListScanItem,
    onRetryLookup: () -> Unit,
) {
    val color = if (item.isScanned) PULL_LIST_UPC_SCANNED else PULL_LIST_UPC_PENDING
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (item.lookupFailed) Modifier.clickable(role = Role.Button, onClick = onRetryLookup) else Modifier)
            .background(if (item.isScanned) PULL_LIST_UPC_SCANNED.copy(alpha = 0.15f) else Color.Transparent)
            .padding(vertical = 4.dp)
            .semantics { contentDescription = "${item.comicBook.displayTitle}, ${if (item.isScanned) "scanned" else "not scanned"}" },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverImage(item.comicBook.coverA.imageUrl, item.comicBook.displayTitle, Modifier.width(SCAN_COVER_WIDTH))
        Column(Modifier.weight(1f)) {
            Text(item.comicBook.displayTitle, style = MaterialTheme.typography.titleSmall)
            Text(
                when {
                    item.isLoading -> "Loading UPC…"
                    item.lookupFailed && item.primaryUpc == null -> "Couldn't load UPC. Tap to retry"
                    else -> item.primaryUpc ?: "No UPC in the catalog"
                },
                color = color,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (item.isScanned) Text("✓", color = color, style = MaterialTheme.typography.titleMedium)
    }
}
