package com.guturner.longbox.ui.tagging

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId

/**
 * Which comics the arc sheet is open for, if any (FIX-97). It's kept across a trip to the arcs page:
 * the sheet closes while the user adds, changes or deletes arcs there, and opens again for the same
 * comics when they come back.
 */
@Stable
internal class ArcSheetVisibility(
    entryIds: List<ComicBookCollectionEntryId>? = null,
    private var reopenOnReturn: Boolean = false,
) {
    /** The comics the sheet is open for; null while it's closed. */
    var entryIds by mutableStateOf(entryIds)
        private set

    /** The comics it was open for when the user went to the arcs page, to open for again on the way back. */
    private var shownBeforeLeaving: List<ComicBookCollectionEntryId>? = null

    val isOpen: Boolean get() = entryIds != null

    fun open(entryIds: List<ComicBookCollectionEntryId>) {
        this.entryIds = entryIds
        shownBeforeLeaving = null
        reopenOnReturn = false
    }

    fun close() {
        entryIds = null
        shownBeforeLeaving = null
        reopenOnReturn = false
    }

    /** Closes the sheet for the trip to the arcs page, remembering to open it again on the way back. */
    fun leaveForArcsPage() {
        reopenOnReturn = isOpen
        shownBeforeLeaving = entryIds
        entryIds = null
    }

    /** Opens the sheet again if the screen is coming back from the arcs page; true when it did. */
    fun returnFromArcsPage(): Boolean {
        if (!reopenOnReturn) return false
        reopenOnReturn = false
        entryIds = shownBeforeLeaving
        shownBeforeLeaving = null
        return entryIds != null
    }

    companion object {
        /** Saved as [reopen, then the ids it's open for (or will open for)], which every platform can keep. */
        val saver: Saver<ArcSheetVisibility, Any> = listSaver(
            save = { visibility ->
                val ids = visibility.entryIds ?: visibility.shownBeforeLeaving.orEmpty()
                listOf(visibility.reopenOnReturn.toString()) + ids.map { it.value }
            },
            restore = { saved ->
                val reopen = saved.first().toBoolean()
                val ids = saved.drop(1).map(::ComicBookCollectionEntryId)
                if (reopen) {
                    ArcSheetVisibility(reopenOnReturn = true).also { it.shownBeforeLeaving = ids }
                } else {
                    ArcSheetVisibility(ids.takeIf { it.isNotEmpty() })
                }
            },
        )
    }
}

/**
 * The arc sheet's visibility for a screen, kept while the screen is on the back stack (FIX-97).
 * [onReturnFromArcsPage] runs when the sheet opens again on the way back, to catch up on what changed there.
 */
@Composable
internal fun rememberArcSheetVisibility(onReturnFromArcsPage: () -> Unit = {}): ArcSheetVisibility {
    val visibility = rememberSaveable(saver = ArcSheetVisibility.saver) { ArcSheetVisibility() }
    LaunchedEffect(visibility) {
        if (visibility.returnFromArcsPage()) onReturnFromArcsPage()
    }
    return visibility
}
