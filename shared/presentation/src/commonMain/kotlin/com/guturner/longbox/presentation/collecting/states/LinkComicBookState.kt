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
