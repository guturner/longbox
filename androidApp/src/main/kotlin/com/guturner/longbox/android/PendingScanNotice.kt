package com.guturner.longbox.android

import com.guturner.longbox.domain.collecting.entities.PendingScanSummary

/** What the pending scans notification says (FEAT-39); kept apart from the Android API so it can be unit tested. */
internal data class PendingScanNotice(
    val title: String,
    val text: String,
    /** Offer Remove All: only when there are failed lookups to remove. */
    val showRemoveAll: Boolean,
    /** Can't be swiped away while scans are still uploading or being looked up. */
    val ongoing: Boolean,
)

/** The notice for [summary], or null when nothing is waiting and the notification should go away. */
internal fun pendingScanNotice(summary: PendingScanSummary): PendingScanNotice? {
    if (summary.isEmpty) return null
    val inFlight = summary.savedOffline + summary.processing
    val title = if (inFlight > 0) {
        "${scans(inFlight)} pending"
    } else {
        "${scans(summary.lookupFailed)} not found in the catalog"
    }
    // Same words as the placeholder covers (FEAT-38), so the notification and the shelf agree.
    val text = listOfNotNull(
        summary.savedOffline.takeIf { it > 0 }?.let { "$it saved offline" },
        summary.processing.takeIf { it > 0 }?.let { "$it still processing" },
        summary.lookupFailed.takeIf { it > 0 }?.let { "$it not in catalog" },
    ).joinToString(" · ")
    return PendingScanNotice(title = title, text = text, showRemoveAll = summary.lookupFailed > 0, ongoing = inFlight > 0)
}

private fun scans(count: Int) = if (count == 1) "1 scan" else "$count scans"
