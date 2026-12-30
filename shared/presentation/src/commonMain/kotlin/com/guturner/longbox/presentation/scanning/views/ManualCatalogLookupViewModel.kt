package com.guturner.longbox.presentation.scanning.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogSearchRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.collecting.usecases.AddComicBookToCollectionUseCase
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.sorting.results.ContainerRoom
import com.guturner.longbox.domain.sorting.usecases.CheckContainerRoomUseCase
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.UiMessage
import com.guturner.longbox.presentation.common.toLoadable
import com.guturner.longbox.presentation.common.toUiMessage
import com.guturner.longbox.presentation.scanning.constants.ScanMode
import com.guturner.longbox.presentation.scanning.states.ComicOwnership
import com.guturner.longbox.presentation.scanning.states.DuplicateComic
import com.guturner.longbox.presentation.scanning.states.ManualCatalogLookupState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Finds a comic that has no barcode by its publisher, title and issue number, and adds it to the collection or says
 * whether it's there already (FEAT-55). Titles and publishers are picked from the catalog's own as they're typed, since
 * it finds an issue by its series' id: "Batman" alone is dozens of series. Searches wait for a pause in typing.
 *
 * @param targetContainerId Where the comics go: the container being browsed, or null for none.
 */
class ManualCatalogLookupViewModel(
    private val catalogSearchRepository: ComicBookCatalogSearchRepository,
    /** Only read, for what's owned already. */
    private val comicBookCollectionRepository: ComicBookCollectionRepository,
    private val addComicBookToCollectionUseCase: AddComicBookToCollectionUseCase,
    private val checkContainerRoomUseCase: CheckContainerRoomUseCase,
    private val targetContainerId: ContainerId? = null,
    private val searchDebounceMillis: Long = SEARCH_DEBOUNCE_MILLIS,
) : ViewModel() {

    private data class SeriesSearch(
        val query: String = "",
        val publisherId: PublisherId? = null,
    )

    private val mutableState = MutableStateFlow(ManualCatalogLookupState())
    val state: StateFlow<ManualCatalogLookupState> = mutableState.asStateFlow()

    private val publisherSearch = MutableStateFlow("")
    private val seriesSearch = MutableStateFlow(SeriesSearch())
    private var issueSearch: Job? = null

    init {
        viewModelScope.launch { publisherSearch.collectLatest { searchPublishers(it) } }
        viewModelScope.launch { seriesSearch.collectLatest { searchSeries(it) } }
    }

    fun updatePublisher(query: String) {
        val wasNarrowed = mutableState.value.selectedPublisher != null
        mutableState.update { it.copy(publisherQuery = query, selectedPublisher = null) }
        publisherSearch.value = query.trim()
        if (wasNarrowed) publisherChanged()
    }

    fun selectPublisher(publisher: ComicBookPublisher) {
        mutableState.update { it.copy(publisherQuery = publisher.name, selectedPublisher = publisher, publishers = Loadable.Ready(emptyList())) }
        publisherSearch.value = ""
        publisherChanged()
    }

    /** Any change to the title typed needs its series picked again. */
    fun updateTitle(query: String) {
        issueSearch?.cancel()
        mutableState.update { it.copy(titleQuery = query, selectedSeries = null, issues = null) }
        seriesSearch.value = SeriesSearch(query.trim(), mutableState.value.selectedPublisher?.id)
    }

    fun selectSeries(series: ComicBookSeriesSummary) {
        issueSearch?.cancel()
        mutableState.update { it.copy(titleQuery = series.displayName, selectedSeries = series, series = Loadable.Ready(emptyList()), issues = null) }
        seriesSearch.value = SeriesSearch()
    }

    fun updateIssueNumber(issueNumber: String) {
        issueSearch?.cancel()
        mutableState.update { it.copy(issueNumber = issueNumber, issues = null) }
    }

    fun findIssues() {
        val current = mutableState.value
        val series = current.selectedSeries ?: return
        if (!current.canFind) return
        clearAnswer()
        mutableState.update { it.copy(issues = Loadable.Loading) }
        issueSearch = viewModelScope.launch {
            val found = catalogSearchRepository.searchIssues(series.id, current.issueNumber.trim()).toLoadable()
            mutableState.update { it.copy(issues = found) }
        }
    }

    /** The issue in hand: added, after asking if there's a copy already, or only checked for, as [mode] says. */
    fun choose(
        comicBook: ComicBook,
        mode: ScanMode,
    ) {
        if (mutableState.value.isAdding) return
        clearAnswer()
        viewModelScope.launch {
            val copies = copiesOf(comicBook.id).sumOf { it.copyCount }
            when {
                mode == ScanMode.CHECK -> mutableState.update { it.copy(ownership = ComicOwnership(comicBook, copies)) }
                copies > 0 -> mutableState.update { it.copy(duplicatePending = DuplicateComic(comicBook, copies)) }
                else -> add(comicBook)
            }
        }
    }

    /** "I bought it", of the comic last checked for. */
    fun addCheckedComic() {
        val checked = mutableState.value.ownership ?: return
        viewModelScope.launch {
            if (add(checked.comicBook)) mutableState.update { it.copy(ownership = checked.copy(copyCount = checked.copyCount + 1, isJustAdded = true)) }
        }
    }

    fun confirmAddCopy() {
        val duplicate = mutableState.value.duplicatePending ?: return
        dismissDuplicate()
        viewModelScope.launch { add(duplicate.comicBook) }
    }

    fun dismissDuplicate() = mutableState.update { it.copy(duplicatePending = null) }

    /** Takes the last answer off, as when switching between adding and checking. */
    fun clearAnswer() = mutableState.update { it.copy(ownership = null, message = null) }

    /** Adds a copy and gets ready for the next issue of the same series; returns whether it was added. */
    private suspend fun add(comicBook: ComicBook): Boolean {
        if (mutableState.value.isAdding) return false
        mutableState.update { it.copy(isAdding = true, message = null) }
        val refusal = refusalToAdd(comicBook)
        mutableState.update {
            if (refusal == null) {
                it.copy(isAdding = false, issueNumber = "", issues = null, message = UiMessage("Added ${comicBook.displayTitle}", isError = false))
            } else {
                it.copy(isAdding = false, message = refusal)
            }
        }
        return refusal == null
    }

    /** Sends the add; why it couldn't be made, or null once it has been. */
    private suspend fun refusalToAdd(comicBook: ComicBook): UiMessage? {
        // Another copy of one added this way before counts on that one, and takes no more room.
        if (targetContainerId != null && copiesOf(comicBook.id).none { it.scannedBarcode == null }) {
            val room = checkContainerRoomUseCase(targetContainerId, newComics = 1)
            if (room is ContainerRoom.Full) return room.toUiMessage()
        }
        val added = addComicBookToCollectionUseCase(comicBook.id, targetContainerId)
        return (added as? Result.Failure)?.error?.toUiMessage()
    }

    private suspend fun copiesOf(id: ComicBookId): List<ComicBookCollectionEntry> =
        comicBookCollectionRepository.observeComicBookCollectionEntries().first().filter { it.comicBook?.id == id }

    /** The titles offered are the publisher's, so a series picked from another one's no longer holds. */
    private fun publisherChanged() {
        val current = mutableState.value
        val publisher = current.selectedPublisher
        val series = current.selectedSeries
        if (series != null && (publisher == null || series.publisher.id == publisher.id)) return
        updateTitle(current.titleQuery)
    }

    private suspend fun searchPublishers(query: String) {
        if (query.length < MIN_QUERY_LENGTH) {
            mutableState.update { it.copy(publishers = Loadable.Ready(emptyList())) }
            return
        }
        mutableState.update { it.copy(publishers = Loadable.Loading) }
        delay(searchDebounceMillis)
        val found = catalogSearchRepository.searchPublishers(query).toLoadable()
        // Typed out in full is as good as picked.
        val named = (found as? Loadable.Ready)?.value?.singleOrNull { it.name.equals(query, ignoreCase = true) }
        if (named != null) selectPublisher(named) else mutableState.update { it.copy(publishers = found) }
    }

    private suspend fun searchSeries(search: SeriesSearch) {
        if (search.query.length < MIN_QUERY_LENGTH) {
            mutableState.update { it.copy(series = Loadable.Ready(emptyList())) }
            return
        }
        mutableState.update { it.copy(series = Loadable.Loading) }
        delay(searchDebounceMillis)
        val found = catalogSearchRepository.searchSeries(search.query, search.publisherId).toLoadable()
        mutableState.update { it.copy(series = found) }
    }

    companion object {
        const val SEARCH_DEBOUNCE_MILLIS = 300L
        const val MIN_QUERY_LENGTH = 2
    }
}
