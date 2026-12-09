package com.guturner.longbox.presentation.pulling.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.collecting.entities.Clock
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.usecases.LookupComicBookInCatalogUseCase
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.pulling.entities.ComicBookReleaseWeek
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.SeriesExclusion
import com.guturner.longbox.domain.pulling.entities.matches
import com.guturner.longbox.domain.pulling.entities.publisherNames
import com.guturner.longbox.domain.pulling.entities.withoutPublisherOf
import com.guturner.longbox.domain.pulling.entities.withoutSeriesOf
import com.guturner.longbox.domain.pulling.repositories.PullListRepository
import com.guturner.longbox.domain.pulling.usecases.LookupWeeklyPullListUseCase
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.toUiMessage
import com.guturner.longbox.presentation.pulling.states.PullListScanItem
import com.guturner.longbox.presentation.pulling.states.PullListScanState
import com.guturner.longbox.presentation.pulling.states.PullListState
import com.guturner.longbox.presentation.pulling.states.allUpcs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class UpcScanResult {
    CHECKED,

    /** The comic was already scanned this session; it stays checked off. */
    ALREADY_SCANNED,
    NOT_FOUND,

    /** No scan session yet, or the comics' UPCs are still loading. */
    NOT_READY,
}

/** A change to the pull list's entries, kept so it can be undone. */
data class PullListEdit(
    val removed: List<PullListEntry>,
    val added: List<PullListEntry>,
)

@OptIn(ExperimentalCoroutinesApi::class)
class PullListViewModel(
    private val pullListRepository: PullListRepository,
    private val lookupWeeklyPullListUseCase: LookupWeeklyPullListUseCase,
    clock: Clock,
    private val lookupComicBookInCatalogUseCase: LookupComicBookInCatalogUseCase,
) : ViewModel() {

    private val week = MutableStateFlow(ComicBookReleaseWeek.containing(clock.today()))
    private val loadedComicBooks = MutableStateFlow<Loadable<List<ComicBook>>>(Loadable.Loading)

    private val pullListPickUps: StateFlow<Set<ComicBookId>> = week
        .flatMapLatest { w -> pullListRepository.observeThisWeekPickUps(w.start) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private val scanSession = MutableStateFlow<PullListScanState?>(null)
    private var scanLookups: Job? = null

    /** The scanning session in progress, or null when the pull list isn't being scanned. */
    val scanState: StateFlow<PullListScanState?> = scanSession.asStateFlow()

    private val skippedIds: StateFlow<Set<ComicBookId>> = week
        .flatMapLatest { w -> pullListRepository.observeThisWeekSkips(w.start) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val state: StateFlow<PullListState> = combine(
        combine(pullListRepository.observePullList(), week, loadedComicBooks) { entries, w, comics -> Triple(entries, w, comics) },
        pullListPickUps,
        skippedIds,
    ) { (entries, currentWeek, comics), checked, skipped ->
        val filtered = when (comics) {
            is Loadable.Ready -> Loadable.Ready(comics.value.filter { comic -> entries.any { it.matches(comic) } })
            else -> comics
        }

        PullListState(
            entries = entries.sortedBy { it.displayName },
            week = currentWeek,
            comicBooks = filtered,
            checkedComicIds = checked,
            skippedComicIds = skipped,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PullListState(week = week.value))

    init {
        // Another device may have changed the pull list since this one last looked.
        refresh()

        // Only the publishers on the pull list are fetched, so the week reloads when that set changes.
        // Other edits (a series of a publisher already followed, a range, an exclusion) just re-filter.
        viewModelScope.launch {
            combine(week, pullListRepository.observePullList().map { it.publisherNames() }.distinctUntilChanged()) { w, publishers -> w to publishers }
                .collectLatest { (w, publishers) -> loadWeek(w, publishers) }
        }
    }

    fun previousWeek() {
        week.update { it.previous() }
    }
    fun nextWeek() {
        week.update { it.next() }
    }

    fun addSeries(entry: PullListEntry.BySeries) {
        viewModelScope.launch { pullListRepository.addToPullList(entry) }
    }

    fun remove(entry: PullListEntry) {
        viewModelScope.launch { pullListRepository.removeFromPullList(entry) }
    }

    /** Stops pulling [comicBook]'s series. Returns the edit for an undo, or null if nothing on the list changed. */
    suspend fun excludeSeries(comicBook: ComicBook): PullListEdit? = edit { it.withoutSeriesOf(comicBook) }

    /** Stops pulling anything from [comicBook]'s publisher. Returns the edit for an undo, or null if nothing changed. */
    suspend fun excludePublisher(comicBook: ComicBook): PullListEdit? = edit { it.withoutPublisherOf(comicBook) }

    /** Takes the account's latest pull list, after saving any changes made here that haven't been yet. */
    fun refresh() {
        viewModelScope.launch { pullListRepository.refreshPullList() }
    }

    /** Starts pulling an excluded title again, by taking it off [entry]'s exclusions. */
    fun includeAgain(
        entry: PullListEntry.ByPublisher,
        exclusion: SeriesExclusion,
    ) {
        viewModelScope.launch {
            pullListRepository.removeFromPullList(entry)
            pullListRepository.addToPullList(entry.copy(excludedSeries = entry.excludedSeries - exclusion))
        }
    }

    fun undo(edit: PullListEdit) {
        viewModelScope.launch {
            edit.added.forEach { pullListRepository.removeFromPullList(it) }
            edit.removed.forEach { pullListRepository.addToPullList(it) }
        }
    }

    fun toggleCheck(comicId: ComicBookId) {
        viewModelScope.launch { pullListRepository.togglePickedUp(week.value.start, comicId) }
    }

    fun toggleSkip(comicId: ComicBookId) {
        viewModelScope.launch { pullListRepository.toggleSkipped(week.value.start, comicId) }
    }

    /**
     * Starts scanning the pull list for the week on screen: lists every comic on it not yet checked off or
     * skipped, then loads each one's UPCs from the catalog, since Metron's weekly releases come without them.
     * Waits for the week to load first; if it can't, there's no session and [checkOffByUpc] answers NOT_READY.
     */
    fun startScanSession() {
        scanLookups?.cancel()
        scanSession.value = null
        scanLookups = viewModelScope.launch {
            val loaded = loadedComicBooks.first { it !is Loadable.Loading }
            val comics = (loaded as? Loadable.Ready)?.value ?: return@launch
            val sessionWeek = week.value
            val entries = pullListRepository.observePullList().first()
            val pickedUp = pullListRepository.observeThisWeekPickUps(sessionWeek.start).first()
            val skipped = pullListRepository.observeThisWeekSkips(sessionWeek.start).first()
            val toScan = comics.filter { comic ->
                entries.any { it.matches(comic) } && comic.id !in pickedUp && comic.id !in skipped
            }
            scanSession.value = PullListScanState(sessionWeek, toScan.map { PullListScanItem(it) })

            // One at a time: the server caches each issue, but a cold cache means a Metron call per comic.
            toScan.forEach { comic ->
                val upcs = when (val detail = lookupComicBookInCatalogUseCase(comic.id)) {
                    is Result.Success -> detail.value.allUpcs()
                    is Result.Failure -> comic.allUpcs()
                }
                scanSession.update { session -> session?.withItem(comic.id) { it.copy(upcs = upcs, isLoading = false) } }
            }
        }
    }

    /** Ends the scanning session. Comics scanned during it stay checked off. */
    fun endScanSession() {
        scanLookups?.cancel()
        scanLookups = null
        scanSession.value = null
    }

    /**
     * Called for each barcode read while scanning the pull list. Checks off the matching comic straight away,
     * so leaving the scanner midway keeps every comic scanned so far.
     *
     * Matching strategy (handles publishers that store 12-digit vs 17-digit UPCs in Metron), over every
     * cover's UPC so a variant cover counts too:
     * 1. Full exact match on 12-digit + 5-digit supplement (most precise, when addOn is available)
     * 2. Prefix match on 12-digit main code only (covers Titan Comics and others whose Metron UPC
     *    includes the supplement but the scanner only returns the main code)
     */
    fun checkOffByUpc(
        mainCode: String,
        addOn: String? = null,
    ): UpcScanResult {
        val session = scanSession.value ?: return UpcScanResult.NOT_READY
        val normMain = mainCode.trimStart('0')
        val normFull = addOn?.let { (mainCode + it).trimStart('0') }
        val normalized = session.items.associate { item -> item.comicBook.id to item.upcs.map { it.trimStart('0') } }

        fun firstOf(matches: List<PullListScanItem>) = matches.firstOrNull { !it.isScanned } ?: matches.firstOrNull()
        val item = normFull?.let { full -> firstOf(session.items.filter { full in normalized.getValue(it.comicBook.id) }) }
            ?: firstOf(session.items.filter { item -> normalized.getValue(item.comicBook.id).any { it.startsWith(normMain) } })

        return when {
            item == null && session.items.any { it.isLoading } -> UpcScanResult.NOT_READY

            item == null -> UpcScanResult.NOT_FOUND

            item.isScanned -> UpcScanResult.ALREADY_SCANNED

            else -> {
                scanSession.update { current -> current?.withItem(item.comicBook.id) { it.copy(isScanned = true) } }
                viewModelScope.launch { checkOff(session.week.start, item.comicBook.id) }
                UpcScanResult.CHECKED
            }
        }
    }

    /** Checks [comicBookId] off, leaving it checked if another device already did. */
    private suspend fun checkOff(
        weekStart: CalendarDate,
        comicBookId: ComicBookId,
    ) {
        if (comicBookId !in pullListRepository.observeThisWeekPickUps(weekStart).first()) {
            pullListRepository.togglePickedUp(weekStart, comicBookId)
        }
    }

    private suspend fun edit(change: (List<PullListEntry>) -> List<PullListEntry>): PullListEdit? {
        val before = pullListRepository.observePullList().first()
        val after = change(before)
        val edit = PullListEdit(removed = before - after.toSet(), added = after - before.toSet())
        if (edit.removed.isEmpty() && edit.added.isEmpty()) return null
        edit.removed.forEach { pullListRepository.removeFromPullList(it) }
        edit.added.forEach { pullListRepository.addToPullList(it) }
        return edit
    }

    private suspend fun loadWeek(
        w: ComicBookReleaseWeek,
        publishers: Set<String>,
    ) {
        loadedComicBooks.value = Loadable.Loading
        loadedComicBooks.value = when (val result = lookupWeeklyPullListUseCase(w, publishers)) {
            is Result.Success -> Loadable.Ready(result.value)
            is Result.Failure -> Loadable.Failed(result.error.toUiMessage())
        }
    }
}
