package com.guturner.longbox.presentation.collecting.states

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.UiMessage

/** Where linking a scan by hand is (FIX-93): finding its series, then its issue. */
enum class LinkComicBookStep { SERIES, ISSUE }

/** The "link to a Metron issue" dialog for a scan the catalog couldn't match (FIX-93). */
data class LinkComicBookState(
    /** The barcode actually scanned, which the copy keeps. */
    val scannedBarcode: String,
    /**
     * A 1976-1993 newsstand code, whose add-on is only the month (FIX-101): the link is for this copy alone, since
     * the same code's other copies may be other years' issues.
     */
    val isPeriodical: Boolean = false,
    /**
     * For a newsstand code, every issue the catalog lists under it, one a year, to pick from without searching
     * (FIX-101); null when there's nothing to list or before it's asked for.
     */
    val barcodeMatches: Loadable<List<ComicBook>>? = null,
    val step: LinkComicBookStep = LinkComicBookStep.SERIES,
    val seriesQuery: String = "",
    val seriesResults: Loadable<List<ComicBookSeriesSummary>> = Loadable.Ready(emptyList()),
    val selectedSeries: ComicBookSeriesSummary? = null,
    /** Starts as the issue number the barcode's add-on gives, when it gives one. */
    val issueNumber: String = "",
    /** The series' issues with [issueNumber]; null until looked up. */
    val issues: Loadable<List<ComicBook>>? = null,
    val isLinking: Boolean = false,
    val error: UiMessage? = null,
    /** Set once the link is made, so the dialog can close. */
    val isLinked: Boolean = false,
)
