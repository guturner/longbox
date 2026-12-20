package com.guturner.longbox.presentation.pulling.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogSearchRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.SeriesExclusion
import com.guturner.longbox.domain.pulling.repositories.PullListRepository
import com.guturner.longbox.domain.pulling.usecases.AddToPullListUseCase
import com.guturner.longbox.domain.pulling.usecases.RemoveFromPullListUseCase
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.toLoadable
import com.guturner.longbox.presentation.pulling.states.PullListBuilderState
import com.guturner.longbox.presentation.pulling.states.PullListBuilderStep
import com.guturner.longbox.presentation.pulling.states.PullListEntryKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Drives the step-by-step "add to pull list" dialog: choose a publisher or a title from catalog
 * search, then narrow a title to an issue range or leave some of a publisher's titles out.
 * Searches wait for a pause in typing, and a newer search cancels an older one.
 */
class PullListBuilderViewModel(
    private val catalogSearchRepository: ComicBookCatalogSearchRepository,
    private val pullListRepository: PullListRepository,
    comicBookCollectionRepository: ComicBookCollectionRepository,
    private val searchDebounceMillis: Long = SEARCH_DEBOUNCE_MILLIS,
    /** Changes to the pull list go through use cases; [pullListRepository] is only read. */
    private val addToPullListUseCase: AddToPullListUseCase = AddToPullListUseCase(pullListRepository),
    private val removeFromPullListUseCase: RemoveFromPullListUseCase = RemoveFromPullListUseCase(pullListRepository),
) : ViewModel() {

    private val mutableState = MutableStateFlow(PullListBuilderState())
    val state: StateFlow<PullListBuilderState> = mutableState.asStateFlow()

    private val catalogSearch = MutableStateFlow(CatalogSearch(PullListEntryKind.PUBLISHER, ""))
    private val exclusionSearch = MutableStateFlow<ExclusionSearch?>(null)

    init {
        viewModelScope.launch {
            comicBookCollectionRepository.observeComicBookCollectionEntries().collect { entries ->
                val comics = entries.mapNotNull { it.comicBook }
                mutableState.update { state ->
                    state.copy(
                        // Release listings carry a placeholder publisher id, so only real catalog ids are useful here.
                        suggestedPublishers = comics.map { it.publisher }.filter { it.id.value > 0 }.distinctBy { it.id }.sortedBy { it.name },
                        suggestedSeries = comics
                            .distinctBy { it.series.id }
                            .map { ComicBookSeriesSummary(it.series.id, it.series.displayName, it.publisher, it.series.yearBegan) }
                            .sortedBy { it.displayName },
                    )
                }
            }
        }
        viewModelScope.launch { catalogSearch.collectLatest { runCatalogSearch(it) } }
        viewModelScope.launch { exclusionSearch.collectLatest { search -> search?.let { runExclusionSearch(it) } } }
    }

    /** Opens the builder fresh, keeping only the suggestions. */
    fun start() {
        mutableState.update { PullListBuilderState(suggestedPublishers = it.suggestedPublishers, suggestedSeries = it.suggestedSeries) }
        catalogSearch.value = CatalogSearch(PullListEntryKind.PUBLISHER, "")
        exclusionSearch.value = null
    }

    fun chooseKind(kind: PullListEntryKind) {
        if (kind == mutableState.value.kind) return
        mutableState.update { it.copy(kind = kind) }
        catalogSearch.value = CatalogSearch(kind, mutableState.value.query)
    }

    fun updateQuery(query: String) {
        mutableState.update { it.copy(query = query) }
        catalogSearch.value = CatalogSearch(mutableState.value.kind, query)
    }

    fun selectPublisher(publisher: ComicBookPublisher) {
        mutableState.update {
            it.copy(
                step = PullListBuilderStep.EXCLUSIONS,
                selectedPublisher = publisher,
                exclusionQuery = "",
                excludedSeries = emptyList(),
            )
        }
        exclusionSearch.value = ExclusionSearch(publisher.id, "")
    }

    fun selectSeries(series: ComicBookSeriesSummary) {
        mutableState.update { it.copy(step = PullListBuilderStep.ISSUE_RANGE, selectedSeries = series, fromIssue = "", toIssue = "") }
    }

    fun updateFromIssue(fromIssue: String) {
        mutableState.update { it.copy(fromIssue = fromIssue) }
    }

    fun updateToIssue(toIssue: String) {
        mutableState.update { it.copy(toIssue = toIssue) }
    }

    fun updateExclusionQuery(query: String) {
        val publisher = mutableState.value.selectedPublisher ?: return
        mutableState.update { it.copy(exclusionQuery = query) }
        exclusionSearch.value = ExclusionSearch(publisher.id, query)
    }

    fun toggleExclusion(series: ComicBookSeriesSummary) {
        mutableState.update { state ->
            val excluded = if (state.excludedSeries.any { it.seriesId == series.id }) {
                state.excludedSeries.filterNot { it.seriesId == series.id }
            } else {
                state.excludedSeries + SeriesExclusion(series.id, series.displayName)
            }
            state.copy(excludedSeries = excluded)
        }
    }

    /** Back to step 1, keeping what was typed into the search. */
    fun back() {
        mutableState.update { it.copy(step = PullListBuilderStep.CHOOSE, selectedPublisher = null, selectedSeries = null) }
        exclusionSearch.value = null
    }

    /**
     * Adds the draft entry; returns false (and adds nothing) until there's a valid one. A publisher
     * replaces any entry already following it, since two would pull the titles one of them excludes.
     */
    fun save(): Boolean {
        val entry = mutableState.value.draft ?: return false
        viewModelScope.launch {
            if (entry is PullListEntry.ByPublisher) {
                pullListRepository.observePullList().first()
                    .filter { it is PullListEntry.ByPublisher && it.publisherName == entry.publisherName && it != entry }
                    .forEach { removeFromPullListUseCase(it) }
            }
            addToPullListUseCase(entry)
        }
        return true
    }

    private suspend fun runCatalogSearch(search: CatalogSearch) {
        val query = search.query.trim()
        if (query.length < MIN_QUERY_LENGTH) {
            mutableState.update { it.copy(publisherResults = Loadable.Ready(emptyList()), seriesResults = Loadable.Ready(emptyList())) }
            return
        }
        delay(searchDebounceMillis)
        when (search.kind) {
            PullListEntryKind.PUBLISHER -> {
                mutableState.update { it.copy(publisherResults = Loadable.Loading) }
                val results = catalogSearchRepository.searchPublishers(query).toLoadable()
                mutableState.update { it.copy(publisherResults = results) }
            }

            PullListEntryKind.TITLE -> {
                mutableState.update { it.copy(seriesResults = Loadable.Loading) }
                val results = catalogSearchRepository.searchSeries(query).toLoadable()
                mutableState.update { it.copy(seriesResults = results) }
            }
        }
    }

    private suspend fun runExclusionSearch(search: ExclusionSearch) {
        // The first, unfiltered page is shown straight away; only typing waits for a pause.
        if (search.query.isNotBlank()) delay(searchDebounceMillis)
        mutableState.update { it.copy(exclusionResults = Loadable.Loading) }
        val results = catalogSearchRepository.searchSeries(search.query.trim(), search.publisherId).toLoadable()
        mutableState.update { it.copy(exclusionResults = results) }
    }

    private data class CatalogSearch(
        val kind: PullListEntryKind,
        val query: String,
    )

    private data class ExclusionSearch(
        val publisherId: PublisherId,
        val query: String,
    )

    companion object {
        const val SEARCH_DEBOUNCE_MILLIS = 300L
        const val MIN_QUERY_LENGTH = 2
    }
}
