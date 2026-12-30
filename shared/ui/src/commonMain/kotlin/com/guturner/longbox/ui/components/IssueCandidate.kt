package com.guturner.longbox.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.common.CalendarDate

/** Test tag on each issue to pick from. */
internal const val ISSUE_CANDIDATE_TAG = "issue-candidate"

/**
 * One of the catalog's issues to pick by its cover: to link a scan to (FIX-93), or to add without a barcode (FEAT-55).
 * Older books have no store date, so their cover date shows instead.
 */
@Composable
internal fun IssueCandidate(
    comic: ComicBook,
    enabled: Boolean,
    onPick: (ComicBook) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onPick(comic) }
            .padding(vertical = 6.dp)
            .testTag(ISSUE_CANDIDATE_TAG),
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
