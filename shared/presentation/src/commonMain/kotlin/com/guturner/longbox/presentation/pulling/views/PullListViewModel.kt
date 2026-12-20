package com.guturner.longbox.presentation.pulling.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.collecting.entities.Clock
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.usecases.LookupComicBookInCatalogUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.marketplace.usecases.FindOnMarketplaceUseCase
import com.guturner.longbox.domain.pulling.constants.PullListMarkKind
import com.guturner.longbox.domain.pulling.entities.ComicBookReleaseWeek
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.SeriesExclusion
import com.guturner.longbox.domain.pulling.entities.matches
import com.guturner.longbox.domain.pulling.entities.publisherNames
import com.guturner.longbox.domain.pulling.entities.withoutPublisherOf
import com.guturner.longbox.domain.pulling.entities.withoutSeriesOf
import com.guturner.longbox.domain.pulling.repositories.PullListRepository
import com.guturner.longbox.domain.pulling.usecases.AddToPullListUseCase
import com.guturner.longbox.domain.pulling.usecases.LookupWeeklyPullListUseCase
import com.guturner.longbox.domain.pulling.usecases.MarkPullListComicUseCase
import com.guturner.longbox.domain.pulling.usecases.RemoveFromPullListUseCase
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.toUiMessage
import com.guturner.longbox.presentation.pulling.states.PendingScan
import com.guturner.longbox.presentation.pulling.states.PullListScanItem
import com.guturner.longbox.presentation.pulling.states.PullListScanState
import com.guturner.longbox.presentation.pulling.states.PullListState
import com.guturner.longbox.presentation.pulling.states.allUpcs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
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

    /**
     * Read before the comic could be matched: the week or some UPCs are still loading (FIX-100). The read is kept
     * and matched as the UPCs come in, and the outcome arrives on [PullListViewModel.queuedScanOutcomes].
     */
    QUEUED,

    /** No scan session, and none starting: the scanner isn't open, or the week couldn't load. */
    NOT_READY,
}

/** What became of a [UpcScanResult.QUEUED] read once the UPCs it was waiting on loaded. */
sealed interface QueuedScanOutcome {
    data class CheckedOff(val comicBook: ComicBook) : QueuedScanOutcome

    /** Every UPC loaded and none matched it. */
    data object NotFound : QueuedScanOutcome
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
    /** Changes to the pull list go through use cases; [pullListRepository] is only read. */
    private val addToPullListUseCase: AddToPullListUseCase = AddToPullListUseCase(pullListRepository),
    private val removeFromPullListUseCase: RemoveFromPullListUseCase = RemoveFromPullListUseCase(pullListRepository),
    private val markPullListComicUseCase: MarkPullListComicUseCase = MarkPullListComicUseCase(pullListRepository),
    /** Find on eBay (FEAT-42): the preferred sellers' listing, else a search; null hides it. */
    private val findOnMarketplaceUseCase: FindOnMarketplaceUseCase? = null,
    /** The marketplace Find on goes to, for the menu ("Find on eBay"); null with [findOnMarketplaceUseCase]. */
    val marketplaceName: String? = null,
) : ViewModel() {

    /** Where Find on [marketplaceName] opens for a comic; null when it's hidden. */
    val findOnMarketplace: (suspend (ComicBook) -> String)? = findOnMarketplaceUseCase?.let { find -> { comic -> find(comic) } }

    private val week = MutableStateFlow(ComicBookReleaseWeek.containing(clock.today()))
    private val loadedComicBooks = MutableStateFlow<Loadable<List<ComicBook>>>(Loadable.Loading)

    private val pullListPickUps: StateFlow<Set<ComicBookId>> = week
        .flatMapLatest { w -> pullListRepository.observeThisWeekPickUps(w.start) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private val scanSession = MutableStateFlow<PullListScanState?>(null)
    private var scanLookups: Job? = null
    private val lookupRetries = mutableListOf<Job>()

    /** Reads taken while the session was still starting, matched once it has its comics. */
    private var readsBeforeSession: List<PendingScan> = emptyList()

    private val queuedOutcomes = MutableSharedFlow<QueuedScanOutcome>(extraBufferCapacity = QUEUED_OUTCOME_BUFFER)

    /** The outcome of each [UpcScanResult.QUEUED] read, as it's settled. */
    val queuedScanOutcomes: SharedFlow<QueuedScanOutcome> = queuedOutcomes.asSharedFlow()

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
        viewModelScope.launch { addToPullListUseCase(entry) }
    }

    fun remove(entry: PullListEntry) {
        viewModelScope.launch { removeFromPullListUseCase(entry) }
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
            removeFromPullListUseCase(entry)
            addToPullListUseCase(entry.copy(excludedSeries = entry.excludedSeries - exclusion))
        }
    }

    fun undo(edit: PullListEdit) {
        viewModelScope.launch {
            edit.added.forEach { removeFromPullListUseCase(it) }
            edit.removed.forEach { addToPullListUseCase(it) }
        }
    }

    fun toggleCheck(comicId: ComicBookId) {
        viewModelScope.launch { markPullListComicUseCase(week.value.start, comicId, PullListMarkKind.PICKED_UP) }
    }

    fun toggleSkip(comicId: ComicBookId) {
        viewModelScope.launch { markPullListComicUseCase(week.value.start, comicId, PullListMarkKind.SKIPPED) }
    }

    /**
     * Starts scanning the pull list for the week on screen: lists every comic on it not yet checked off or
     * skipped, then loads each one's UPCs from the catalog, since Metron's weekly releases come without them.
     * Waits for the week to load first; reads taken meanwhile are queued. If the week can't load, there's no
     * session and [checkOffByUpc] answers NOT_READY.
     */
    fun startScanSession() {
        cancelScanJobs()
        scanSession.value = null
        readsBeforeSession = emptyList()
        scanLookups = viewModelScope.launch {
            val loaded = loadedComicBooks.first { it !is Loadable.Loading }
            val comics = (loaded as? Loadable.Ready)?.value
            if (comics == null) {
                readsBeforeSession = emptyList()
                return@launch
            }
            val sessionWeek = week.value
            val entries = pullListRepository.observePullList().first()
            val pickedUp = pullListRepository.observeThisWeekPickUps(sessionWeek.start).first()
            val skipped = pullListRepository.observeThisWeekSkips(sessionWeek.start).first()
            val toScan = comics.filter { comic ->
                entries.any { it.matches(comic) } && comic.id !in pickedUp && comic.id !in skipped
            }
            scanSession.value = PullListScanState(sessionWeek, toScan.map { PullListScanItem(it) }, pendingScans = readsBeforeSession)
            readsBeforeSession = emptyList()
            settlePendingScans()

            // One at a time: the server caches each issue, but a cold cache means a Metron call per comic.
            toScan.forEach { comic -> loadUpcs(comic) }
        }
    }

    /** Looks [comicBookId]'s UPCs up again, after the catalog couldn't be reached for them. */
    fun retryUpcLookup(comicBookId: ComicBookId) {
        val item = scanSession.value?.items?.firstOrNull { it.comicBook.id == comicBookId } ?: return
        if (!item.lookupFailed) return
        scanSession.update { session -> session?.withItem(comicBookId) { it.copy(isLoading = true, lookupFailed = false) } }
        lookupRetries += viewModelScope.launch { loadUpcs(item.comicBook) }
    }

    /** Ends the scanning session. Comics scanned during it stay checked off; reads still queued are dropped. */
    fun endScanSession() {
        cancelScanJobs()
        scanLookups = null
        readsBeforeSession = emptyList()
        scanSession.value = null
    }

    /**
     * Called for each barcode read while scanning the pull list. Checks off the matching comic straight away,
     * so leaving the scanner midway keeps every comic scanned so far. A read that can't be matched yet because
     * the week or some UPCs are still loading is queued rather than lost (FIX-100): the camera only reports a
     * barcode once while it stays in view, so the user can't simply hold it there until the UPCs arrive.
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
        val read = PendingScan(mainCode, addOn)
        val session = scanSession.value
        if (session == null) {
            if (scanLookups?.isActive != true) return UpcScanResult.NOT_READY
            if (read !in readsBeforeSession) readsBeforeSession = readsBeforeSession + read
            return UpcScanResult.QUEUED
        }
        val item = session.match(read)
        return when {
            item == null && session.items.any { it.isLoading } -> {
                scanSession.update { current -> current?.let { if (read in it.pendingScans) it else it.copy(pendingScans = it.pendingScans + read) } }
                UpcScanResult.QUEUED
            }

            item == null -> UpcScanResult.NOT_FOUND

            item.isScanned -> UpcScanResult.ALREADY_SCANNED

            else -> {
                markScanned(session.week.start, item.comicBook.id)
                UpcScanResult.CHECKED
            }
        }
    }

    private suspend fun loadUpcs(comic: ComicBook) {
        val detail = lookUpWithRetries(comic.id)
        scanSession.update { session ->
            session?.withItem(comic.id) { item ->
                when (detail) {
                    is Result.Success -> item.copy(upcs = detail.value.allUpcs(), isLoading = false, lookupFailed = false)
                    is Result.Failure -> item.copy(upcs = comic.allUpcs(), isLoading = false, lookupFailed = detail.error.isTransient())
                }
            }
        }
        settlePendingScans()
    }

    /** Tries again after a dropped connection or a timeout (slow shop Wi-Fi), never after a refusal. */
    private suspend fun lookUpWithRetries(id: ComicBookId): Result<ComicBook> {
        var result = lookupComicBookInCatalogUseCase(id)
        for (wait in LOOKUP_RETRY_DELAYS_MS) {
            val error = (result as? Result.Failure)?.error ?: return result
            if (!error.isTransient()) return result
            delay((error as? ApplicationError.RateLimited)?.retryAfterSeconds?.times(MILLIS_PER_SECOND) ?: wait)
            result = lookupComicBookInCatalogUseCase(id)
        }
        return result
    }

    /** Matches every queued read against the UPCs loaded so far, and drops those nothing can match any more. */
    private fun settlePendingScans() {
        val session = scanSession.value ?: return
        if (session.pendingScans.isEmpty()) return
        val stillLoading = session.items.any { it.isLoading }
        val waiting = session.pendingScans.filter { read ->
            // Against the latest state, so two reads for issues sharing a main code don't both take the first.
            val item = scanSession.value!!.match(read)
            when {
                item == null && stillLoading -> true

                item == null -> {
                    queuedOutcomes.tryEmit(QueuedScanOutcome.NotFound)
                    false
                }

                else -> {
                    // A copy scanned meanwhile already checked it off; the queued read adds nothing.
                    if (!item.isScanned) {
                        markScanned(session.week.start, item.comicBook.id)
                        queuedOutcomes.tryEmit(QueuedScanOutcome.CheckedOff(item.comicBook))
                    }
                    false
                }
            }
        }
        scanSession.update { it?.copy(pendingScans = waiting) }
    }

    private fun markScanned(
        weekStart: CalendarDate,
        comicBookId: ComicBookId,
    ) {
        scanSession.update { current -> current?.withItem(comicBookId) { it.copy(isScanned = true) } }
        viewModelScope.launch { checkOff(weekStart, comicBookId) }
    }

    private fun cancelScanJobs() {
        scanLookups?.cancel()
        lookupRetries.forEach { it.cancel() }
        lookupRetries.clear()
    }

    /** Checks [comicBookId] off, leaving it checked if another device already did. */
    private suspend fun checkOff(
        weekStart: CalendarDate,
        comicBookId: ComicBookId,
    ) {
        if (comicBookId !in pullListRepository.observeThisWeekPickUps(weekStart).first()) {
            markPullListComicUseCase(weekStart, comicBookId, PullListMarkKind.PICKED_UP)
        }
    }

    private suspend fun edit(change: (List<PullListEntry>) -> List<PullListEntry>): PullListEdit? {
        val before = pullListRepository.observePullList().first()
        val after = change(before)
        val edit = PullListEdit(removed = before - after.toSet(), added = after - before.toSet())
        if (edit.removed.isEmpty() && edit.added.isEmpty()) return null
        edit.removed.forEach { removeFromPullListUseCase(it) }
        edit.added.forEach { addToPullListUseCase(it) }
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

    private companion object {
        /** Waits before each retry of a UPC lookup that couldn't reach the catalog: three tries in all. */
        val LOOKUP_RETRY_DELAYS_MS = listOf(2_000L, 5_000L)
        const val MILLIS_PER_SECOND = 1_000L
        const val QUEUED_OUTCOME_BUFFER = 16
    }
}

/** Worth trying again: the request may get through next time. Never a refusal such as bad credentials. */
private fun ApplicationError.isTransient(): Boolean = this is ApplicationError.Offline || this is ApplicationError.RateLimited
