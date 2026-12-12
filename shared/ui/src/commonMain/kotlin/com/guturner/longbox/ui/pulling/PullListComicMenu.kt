package com.guturner.longbox.ui.pulling

import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.guturner.longbox.domain.collecting.entities.ComicBook

/**
 * What a long press on a pull list comic offers: look for it on a marketplace (FEAT-42), or leave out
 * this one issue (a skip, as long as it hasn't been picked up or skipped already), its whole series, or
 * everything from its publisher.
 */
@Composable
internal fun PullListComicMenu(
    comicBook: ComicBook,
    expanded: Boolean,
    canExcludeIssue: Boolean,
    onDismiss: () -> Unit,
    onExcludeIssue: () -> Unit,
    onExcludeSeries: () -> Unit,
    onExcludePublisher: () -> Unit,
    /** The marketplace's name ("eBay"); with [onFindOnMarketplace], adds "Find on eBay" at the top. */
    marketplaceName: String? = null,
    onFindOnMarketplace: (() -> Unit)? = null,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (marketplaceName != null && onFindOnMarketplace != null) {
            DropdownMenuItem(
                text = { Text("Find on $marketplaceName") },
                onClick = {
                    onDismiss()
                    onFindOnMarketplace()
                },
            )
        }
        if (canExcludeIssue) {
            DropdownMenuItem(
                text = { Text("Exclude this issue") },
                onClick = {
                    onDismiss()
                    onExcludeIssue()
                },
            )
        }
        DropdownMenuItem(
            text = { Text("Exclude series: ${comicBook.series.displayName}") },
            onClick = {
                onDismiss()
                onExcludeSeries()
            },
        )
        DropdownMenuItem(
            text = { Text("Exclude publisher: ${comicBook.publisher.name}") },
            onClick = {
                onDismiss()
                onExcludePublisher()
            },
        )
    }
}
