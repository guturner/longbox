package com.guturner.longbox.presentation.pulling.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.collecting.entities.Clock
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.pulling.constants.DEFAULT_PULL_LIST_PUBLISHERS
import com.guturner.longbox.domain.pulling.entities.ComicBookReleaseWeek
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.matches
import com.guturner.longbox.domain.pulling.repositories.PullListRepository
import com.guturner.longbox.domain.pulling.usecases.LookupWeeklyPullListUseCase
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.toUiMessage
import com.guturner.longbox.presentation.pulling.states.PullListState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class UpcScanResult { CHECKED, NOT_FOUND, NOT_READY }

@OptIn(ExperimentalCoroutinesApi::class)
class PullListViewModel(
    private val pullListRepository: PullListRepository,
    comicBookCollectionRepository: ComicBookCollectionRepository,
    private val lookupWeeklyPullListUseCase: LookupWeeklyPullListUseCase,
    clock: Clock,
) : ViewModel() {

    private val week = MutableStateFlow(ComicBookReleaseWeek.containing(clock.today()))
    private val loadedComicBooks = MutableStateFlow<Loadable<List<ComicBook>>>(Loadable.Loading)

    private val pullListPickUps: StateFlow<Set<ComicBookId>> = week
        .flatMapLatest { w -> pullListRepository.observeThisWeekPickUps(w.start) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private val skippedIds: StateFlow<Set<ComicBookId>> = week
        .flatMapLatest { w -> pullListRepository.observeThisWeekSkips(w.start) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private val knownPublishers: StateFlow<List<String>> = comicBookCollectionRepository.observeComicBookCollectionEntries()
        .map { entries ->
            val fromCollection = entries.mapNotNull { it.comicBook?.publisher?.name }
            (DEFAULT_PULL_LIST_PUBLISHERS + fromCollection).distinct().sorted()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DEFAULT_PULL_LIST_PUBLISHERS.sorted())

    private val seriesInCollection: StateFlow<List<PullListEntry.BySeries>> = comicBookCollectionRepository.observeComicBookCollectionEntries()
        .map { entries ->
            entries.mapNotNull { it.comicBook }
                .distinctBy { it.series.id }
                .map { PullListEntry.BySeries(it.series.id, it.series.displayName, it.publisher.name) }
                .sortedBy { it.seriesName }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val state: StateFlow<PullListState> = combine(
        combine(pullListRepository.observePullList(), week, loadedComicBooks) { entries, w, comics -> Triple(entries, w, comics) },
        combine(pullListPickUps, skippedIds, knownPublishers) { checked, skipped, publishers -> Triple(checked, skipped, publishers) },
        seriesInCollection,
    ) { (entries, currentWeek, comics), (checked, skipped, publishers), seriesInColl ->
        val filtered = when (comics) {
            is Loadable.Ready -> Loadable.Ready(comics.value.filter { comic -> entries.any { it.matches(comic) } })
            else -> comics
        }

        PullListState(
            entries = entries.sortedBy { it.displayName },
            knownPublishers = publishers,
            week = currentWeek,
            comicBooks = filtered,
            checkedComicIds = checked,
            skippedComicIds = skipped,
            seriesInCollection = seriesInColl,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PullListState(week = week.value))

    init {
        viewModelScope.launch {
            week.collect { w -> loadWeek(w) }
        }
    }

    fun previousWeek() {
        week.update { it.previous() }
    }
    fun nextWeek() {
        week.update { it.next() }
    }

    fun addPublisher(name: String) {
        viewModelScope.launch { pullListRepository.addToPullList(PullListEntry.ByPublisher(name)) }
    }

    fun addSeries(entry: PullListEntry.BySeries) {
        viewModelScope.launch { pullListRepository.addToPullList(entry) }
    }

    fun remove(entry: PullListEntry) {
        viewModelScope.launch { pullListRepository.removeFromPullList(entry) }
    }

    fun toggleCheck(comicId: ComicBookId) {
        viewModelScope.launch { pullListRepository.togglePickedUp(week.value.start, comicId) }
    }

    fun toggleSkip(comicId: ComicBookId) {
        viewModelScope.launch { pullListRepository.toggleSkipped(week.value.start, comicId) }
    }

    /**
     * Called when a barcode is scanned from the pull list screen. Checks off the matching comic if found.
     *
     * Matching strategy (handles publishers that store 12-digit vs 17-digit UPCs in Metron):
     * 1. Full exact match on 12-digit + 5-digit supplement (most precise, when addOn is available)
     * 2. Prefix match on 12-digit main code only (covers Titan Comics and others whose Metron UPC
     *    includes the supplement but the scanner only returns the main code)
     */
    fun checkOffByUpc(
        mainCode: String,
        addOn: String? = null,
    ): UpcScanResult {
        val comics = (loadedComicBooks.value as? Loadable.Ready)?.value
        if (comics == null) {
            println("LONGBOX-PULL: NOT_READY — comics not loaded (state=${loadedComicBooks.value::class.simpleName})")
            return UpcScanResult.NOT_READY
        }
        val normMain = mainCode.trimStart('0')
        val normFull = addOn?.let { (mainCode + it).trimStart('0') }
        println("LONGBOX-PULL: scan mainCode=$mainCode addOn=$addOn normMain=$normMain normFull=$normFull comics=${comics.size}")
        val comic = normFull?.let { full -> comics.firstOrNull { it.upc?.trimStart('0') == full } }
            ?: comics.firstOrNull { it.upc?.trimStart('0').let { upc -> upc != null && upc.startsWith(normMain) } }
        if (comic == null) {
            println("LONGBOX-PULL: NOT_FOUND — sample UPCs: ${comics.take(8).map { it.upc }}")
            return UpcScanResult.NOT_FOUND
        }
        println("LONGBOX-PULL: CHECKED — matched \"${comic.displayTitle}\" upc=${comic.upc}")
        viewModelScope.launch { pullListRepository.togglePickedUp(week.value.start, comic.id) }
        return UpcScanResult.CHECKED
    }

    private fun loadWeek(w: ComicBookReleaseWeek) {
        loadedComicBooks.value = Loadable.Loading
        viewModelScope.launch {
            val result = lookupWeeklyPullListUseCase(w, publishers = emptySet())
            if (week.value != w) return@launch
            loadedComicBooks.value = when (result) {
                is Result.Success -> Loadable.Ready(result.value)
                is Result.Failure -> Loadable.Failed(result.error.toUiMessage())
            }
        }
    }
}
