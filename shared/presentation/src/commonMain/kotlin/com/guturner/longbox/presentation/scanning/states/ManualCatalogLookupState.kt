package com.guturner.longbox.presentation.scanning.states

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.UiMessage

/** A comic already in the library, to ask about before adding another copy. */
data class DuplicateComic(
    val comicBook: ComicBook,
    val copyCount: Int,
)

/** Whether [comicBook] is in the library: no copies, or how many. */
data class ComicOwnership(
    val comicBook: ComicBook,
    val copyCount: Int,
    /** Bought and added since it was looked up. */
    val isJustAdded: Boolean = false,
)

/** Manual Lookup for a comic with no barcode (FEAT-55): its publisher, title and issue number, and what the catalog has for them. */
data class ManualCatalogLookupState(
    val publisherQuery: String = "",
    /** Publishers matching [publisherQuery], to pick from; empty once one is picked. */
    val publishers: Loadable<List<ComicBookPublisher>> = Loadable.Ready(emptyList()),
    /** Narrows the titles to its own; null searches every publisher's. */
    val selectedPublisher: ComicBookPublisher? = null,
    val titleQuery: String = "",
    /** Series matching [titleQuery], to pick from; empty once one is picked. */
    val series: Loadable<List<ComicBookSeriesSummary>> = Loadable.Ready(emptyList()),
    val selectedSeries: ComicBookSeriesSummary? = null,
    val issueNumber: String = "",
    /** The series' issues with [issueNumber]; null until looked up. */
    val issues: Loadable<List<ComicBook>>? = null,
    val isAdding: Boolean = false,
    val duplicatePending: DuplicateComic? = null,
    /** What the last "Already In Collection?" found. */
    val ownership: ComicOwnership? = null,
    /** How the last add went. */
    val message: UiMessage? = null,
) {
    /** The catalog finds an issue by its series and number; the publisher only helps find the series. */
    val canFind: Boolean get() = selectedSeries != null && issueNumber.isNotBlank() && issues != Loadable.Loading && !isAdding
}
