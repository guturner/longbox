package com.guturner.longbox.presentation.collecting.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogSearchRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionLinkRepository
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.scanning.results.ComicBookBarcodeParseResult
import com.guturner.longbox.presentation.collecting.states.LinkComicBookState
import com.guturner.longbox.presentation.collecting.states.LinkComicBookStep
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.toLoadable
import com.guturner.longbox.presentation.common.toUiMessage
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Links a scan the catalog couldn't match to its comic by hand (FIX-93): find the series, then the issue, then
 * confirm against its cover. The copy keeps the barcode scanned, and is marked as linked by hand, since the
 * catalog's data for the issue has a problem. Series searches wait for a pause in typing. A 1976-1993 newsstand
 * code starts with the issues the catalog lists under it, one a year, since the code can't say which year (FIX-101).
 */
class LinkComicBookViewModel(
    private val entry: ComicBookCollectionEntry,
    private val catalogSearchRepository: ComicBookCatalogSearchRepository,
    private val linkRepository: ComicBookCollectionLinkRepository,
    private val searchDebounceMillis: Long = SEARCH_DEBOUNCE_MILLIS,
) : ViewModel() {

    private val barcode = (ComicBookBarcode.parse(entry.scannedBarcode) as? ComicBookBarcodeParseResult.Valid)?.barcode

    private val mutableState = MutableStateFlow(
        LinkComicBookState(
            scannedBarcode = entry.scannedBarcode,
            isPeriodical = barcode?.isPeriodical == true,
            issueNumber = barcode?.issueNumberHint?.toString().orEmpty(),
        ),
    )
    val state: StateFlow<LinkComicBookState> = mutableState.asStateFlow()

    private val seriesQuery = MutableStateFlow("")
    private var issueSearch: Job? = null

    init {
        viewModelScope.launch { seriesQuery.collectLatest { runSeriesSearch(it) } }
        if (barcode?.isPeriodical == true) loadBarcodeMatches()
    }

    /** Lists the issues the catalog has under the newsstand code again, after a failed lookup (FIX-101). */
    fun loadBarcodeMatches() {
        viewModelScope.launch {
            mutableState.update { it.copy(barcodeMatches = Loadable.Loading) }
            val matches = catalogSearchRepository.searchIssuesByBarcode(entry.scannedBarcode).toLoadable()
            mutableState.update { it.copy(barcodeMatches = matches) }
        }
    }

    fun updateSeriesQuery(query: String) {
        mutableState.update { it.copy(seriesQuery = query) }
        seriesQuery.value = query
    }

    /** Picks the series and, when the barcode gave an issue number, looks that issue up straight away. */
    fun selectSeries(series: ComicBookSeriesSummary) {
        mutableState.update { it.copy(step = LinkComicBookStep.ISSUE, selectedSeries = series, issues = null, error = null) }
        if (mutableState.value.issueNumber.isNotBlank()) findIssues()
    }

    fun updateIssueNumber(issueNumber: String) {
        mutableState.update { it.copy(issueNumber = issueNumber, issues = null) }
    }

    fun findIssues() {
        val series = mutableState.value.selectedSeries ?: return
        val number = mutableState.value.issueNumber.trim()
        if (number.isEmpty()) return
        issueSearch?.cancel()
        issueSearch = viewModelScope.launch {
            mutableState.update { it.copy(issues = Loadable.Loading) }
            val issues = catalogSearchRepository.searchIssues(series.id, number).toLoadable()
            mutableState.update { it.copy(issues = issues) }
        }
    }

    /** Back to the series search, keeping what was typed. */
    fun back() {
        issueSearch?.cancel()
        mutableState.update { it.copy(step = LinkComicBookStep.SERIES, selectedSeries = null, issues = null, error = null) }
    }

    fun link(comicBook: ComicBook) {
        if (mutableState.value.isLinking) return
        mutableState.update { it.copy(isLinking = true, error = null) }
        viewModelScope.launch {
            when (val result = linkRepository.linkComicBookCollectionEntry(entry.id, comicBook.id)) {
                is Result.Success -> mutableState.update { it.copy(isLinking = false, isLinked = true) }
                is Result.Failure -> mutableState.update { it.copy(isLinking = false, error = result.error.toUiMessage()) }
            }
        }
    }

    private suspend fun runSeriesSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.length < MIN_QUERY_LENGTH) {
            mutableState.update { it.copy(seriesResults = Loadable.Ready(emptyList())) }
            return
        }
        delay(searchDebounceMillis)
        mutableState.update { it.copy(seriesResults = Loadable.Loading) }
        val results = catalogSearchRepository.searchSeries(trimmed).toLoadable()
        mutableState.update { it.copy(seriesResults = results) }
    }

    companion object {
        const val SEARCH_DEBOUNCE_MILLIS = 300L
        const val MIN_QUERY_LENGTH = 2
    }
}
