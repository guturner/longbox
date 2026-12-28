package com.guturner.longbox.presentation

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogSearchRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionLinkRepository
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.crediting.entities.ComicBookCreator
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.pulling.entities.ComicBookReleaseWeek
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.matches
import com.guturner.longbox.domain.pulling.repositories.PullListRepository
import com.guturner.longbox.domain.session.entities.SyncState
import com.guturner.longbox.domain.session.repositories.SessionRepository
import com.guturner.longbox.domain.session.repositories.SyncRepository
import com.guturner.longbox.domain.tasking.constants.AsyncTaskKind
import com.guturner.longbox.domain.tasking.repositories.AsyncTaskRunnerRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/*
 * Shared fakes for the presentation layer: repositories that work, in memory. Assert on what a ViewModel shows, or on
 * what they hold afterwards. Only what costs something outside the app is counted: catalog lookups and searches
 * (Metron's rate limit), and refreshes (the home server, while polling). Each succeeds by default; set an *Error field
 * to make the next call fail, and a gate to hold a call in flight until the test completes it.
 */

/** Catalog lookups: comics, creators and story arcs by id, and releases by week. */
class FakeComicBookCatalogRepository(var comicBooks: List<ComicBook> = emptyList()) : ComicBookCatalogRepository {
    /** Ids passed to [findComicBookById], in call order. */
    val lookups = mutableListOf<ComicBookId>()

    /** Applies to every by-id lookup (comic, creator, story arc). */
    var lookupError: ApplicationError? = null

    /** Errors for the next by-id lookups, one each, before [lookupError] applies. */
    val lookupErrors = ArrayDeque<ApplicationError>()

    /** Holds every by-id lookup (comic, creator, story arc) in flight. */
    var lookupGate: CompletableDeferred<Unit>? = null

    /** Creators and story arcs the catalog knows; other ids come back NotFound. */
    val creators = mutableListOf<ComicBookCreator>()
    val storyArcs = mutableListOf<StoryArc>()
    val creatorLookups = mutableListOf<ComicBookCreatorId>()
    val storyArcLookups = mutableListOf<StoryArcId>()

    /** Weeks passed to [findComicBookReleasesInRange], in call order. */
    val requestedWeeks = mutableListOf<ComicBookReleaseWeek>()

    /** Publisher sets passed to [findComicBookReleasesInRange], in the same order as [requestedWeeks]. */
    val requestedPublishers = mutableListOf<Set<String>>()

    /** Per-week releases; weeks without an entry get [comicBooks]. */
    val comicBooksByWeekStart = mutableMapOf<CalendarDate, List<ComicBook>>()
    val gatesByWeekStart = mutableMapOf<CalendarDate, CompletableDeferred<Unit>>()
    var releasesError: ApplicationError? = null

    /** Holds a single publisher's releases in flight, so a test can watch the others stream in first. */
    val gatesByPublisher = mutableMapOf<String, CompletableDeferred<Unit>>()

    /** Fails only the requests that ask for these publishers. */
    val releasesErrorsByPublisher = mutableMapOf<String, ApplicationError>()

    /**
     * Full catalog records by id, for comics whose record differs from their weekly release listing (Metron's
     * releases leave out UPCs). Ids without one fall back to [comicBooks].
     */
    val details = mutableMapOf<ComicBookId, ComicBook>()

    override suspend fun findComicBookById(id: ComicBookId): Result<ComicBook> {
        lookups += id
        return lookUp { details[id] ?: comicBooks.firstOrNull { it.id == id } }
    }
    override suspend fun findComicBookCreatorById(id: ComicBookCreatorId): Result<ComicBookCreator> {
        creatorLookups += id
        return lookUp { creators.firstOrNull { it.id == id } }
    }
    override suspend fun findStoryArcById(id: StoryArcId): Result<StoryArc> {
        storyArcLookups += id
        return lookUp { storyArcs.firstOrNull { it.id == id } }
    }
    override suspend fun findComicBookReleasesInRange(
        from: CalendarDate,
        to: CalendarDate,
        publisherNames: Set<String>,
    ): Result<List<ComicBook>> {
        requestedWeeks += ComicBookReleaseWeek(from, to)
        requestedPublishers += publisherNames
        gatesByWeekStart[from]?.await()
        publisherNames.forEach { gatesByPublisher[it]?.await() }
        releasesError?.let { return Result.Failure(it) }
        publisherNames.firstNotNullOfOrNull { releasesErrorsByPublisher[it] }?.let { return Result.Failure(it) }
        return Result.Success(comicBooksByWeekStart[from] ?: comicBooks)
    }

    private suspend fun <T : Any> lookUp(find: () -> T?): Result<T> {
        lookupGate?.await()
        lookupErrors.removeFirstOrNull()?.let { return Result.Failure(it) }
        lookupError?.let { return Result.Failure(it) }
        return find()?.let { Result.Success(it) } ?: Result.Failure(ApplicationError.NotFound)
    }
}

/** Type-ahead catalog search over in-memory lists, matching names case-insensitively. */
class FakeComicBookCatalogSearchRepository : ComicBookCatalogSearchRepository {
    val publishers = mutableListOf<ComicBookPublisher>()
    val series = mutableListOf<ComicBookSeriesSummary>()

    /** Queries passed to [searchPublishers] and [searchSeries], in call order. */
    val publisherQueries = mutableListOf<String>()
    val seriesQueries = mutableListOf<Pair<String, PublisherId?>>()

    val storyArcs = mutableListOf<StoryArcRef>()
    val storyArcQueries = mutableListOf<String>()

    var searchError: ApplicationError? = null

    /** Issues to link a scan to by hand, by (series, number) (FIX-93). */
    val issues = mutableMapOf<Pair<ComicBookSeriesId, String>, List<ComicBook>>()
    val issueQueries = mutableListOf<Pair<ComicBookSeriesId, String>>()

    override suspend fun searchIssues(
        seriesId: ComicBookSeriesId,
        issueNumber: String,
    ): Result<List<ComicBook>> {
        issueQueries += seriesId to issueNumber
        return searchError?.let { Result.Failure(it) } ?: Result.Success(issues[seriesId to issueNumber].orEmpty())
    }

    /** Issues the catalog lists under a barcode (FIX-101). */
    val issuesByBarcode = mutableMapOf<String, List<ComicBook>>()
    val barcodeQueries = mutableListOf<String>()

    override suspend fun searchIssuesByBarcode(barcode: String): Result<List<ComicBook>> {
        barcodeQueries += barcode
        return searchError?.let { Result.Failure(it) } ?: Result.Success(issuesByBarcode[barcode].orEmpty())
    }

    override suspend fun searchStoryArcs(query: String): Result<List<StoryArcRef>> {
        storyArcQueries += query
        searchError?.let { return Result.Failure(it) }
        return Result.Success(storyArcs.filter { it.name.contains(query, ignoreCase = true) })
    }

    override suspend fun searchPublishers(query: String): Result<List<ComicBookPublisher>> {
        publisherQueries += query
        searchError?.let { return Result.Failure(it) }
        return Result.Success(publishers.filter { it.name.contains(query, ignoreCase = true) })
    }

    override suspend fun searchSeries(
        query: String,
        publisherId: PublisherId?,
    ): Result<List<ComicBookSeriesSummary>> {
        seriesQueries += query to publisherId
        searchError?.let { return Result.Failure(it) }
        return Result.Success(
            series.filter { it.displayName.contains(query, ignoreCase = true) && (publisherId == null || it.publisher.id == publisherId) },
        )
    }
}

/** Offline-first sync status. Starts at home (server reachable, nothing queued); set [state] to simulate roaming. */
class FakeSyncRepository : SyncRepository {
    override val state = MutableStateFlow(SyncState(isServerReachable = true, pendingChanges = 0, lastSyncedAtEpochMillis = null))
    var syncCount = 0
    override suspend fun syncNow(): Result<Unit> {
        syncCount++
        return Result.Success(Unit)
    }
}

/**
 * Behaves like the token-backed session repository: restoring signs in when a saved session
 * exists, and sign-in succeeds unless [signInError] is set. Set
 * [restoreGate] to hold the startup restore in flight.
 */
class FakeSessionRepository : SessionRepository {
    override val isSignedIn = MutableStateFlow(false)
    var hasSavedSession = false
    var restoreGate: CompletableDeferred<Unit>? = null
    var signInError: ApplicationError? = null
    var restoreCount = 0

    /** Set to have the server give no page to sign in on. */
    var signInPageError: ApplicationError? = null

    /** Who signed in: the address the browser came back to for the session that's open, or null. */
    var signedInWith: String? = null

    override suspend fun restoreSession(): Boolean {
        restoreCount++
        restoreGate?.await()
        isSignedIn.value = hasSavedSession
        return hasSavedSession
    }
    override suspend fun startSignIn(returnTo: String): Result<String> =
        signInPageError?.let { Result.Failure(it) } ?: Result.Success("https://longbox.test/sign-in?return_to=$returnTo")

    override suspend fun finishSignIn(returnedTo: String): Result<Unit> {
        signInError?.let { return Result.Failure(it) }
        signedInWith = returnedTo
        isSignedIn.value = true
        return Result.Success(Unit)
    }
    override suspend fun signOut() {
        signedInWith = null
        isSignedIn.value = false
    }
}

/**
 * In-memory pull list that behaves like the local key-value store: entries, pick-ups and skips
 * are observable, and pick-ups and skips are kept per week.
 */
class FakePullListRepository : PullListRepository {
    val entries = MutableStateFlow(emptyList<PullListEntry>())
    var refreshes = 0
    private val pickUpsByWeekStart = mutableMapOf<CalendarDate, MutableStateFlow<Set<ComicBookId>>>()
    private val skipsByWeekStart = mutableMapOf<CalendarDate, MutableStateFlow<Set<ComicBookId>>>()

    /** The comics picked up in the week starting [weekStart]. */
    fun pickedUp(weekStart: CalendarDate): Set<ComicBookId> = pickUps(weekStart).value

    private fun pickUps(weekStart: CalendarDate) = pickUpsByWeekStart.getOrPut(weekStart) { MutableStateFlow(emptySet()) }
    private fun skips(weekStart: CalendarDate) = skipsByWeekStart.getOrPut(weekStart) { MutableStateFlow(emptySet()) }

    override fun observePullList(): Flow<List<PullListEntry>> = entries
    override suspend fun addToPullList(entry: PullListEntry) = entries.update { if (entry in it) it else it + entry }
    override suspend fun removeFromPullList(entry: PullListEntry) = entries.update { it - entry }
    override suspend fun refreshPullList(): Result<Unit> {
        refreshes++
        return Result.Success(Unit)
    }
    override suspend fun isComicBookOnPullList(comicBook: ComicBook): Boolean = entries.value.any { it.matches(comicBook) }
    override fun observeThisWeekPickUps(weekStart: CalendarDate): Flow<Set<ComicBookId>> = pickUps(weekStart)
    override suspend fun togglePickedUp(
        weekStart: CalendarDate,
        comicBookId: ComicBookId,
    ) {
        pickUps(weekStart).update { if (comicBookId in it) it - comicBookId else it + comicBookId }
    }
    override fun observeThisWeekSkips(weekStart: CalendarDate): Flow<Set<ComicBookId>> = skips(weekStart)
    override suspend fun toggleSkipped(
        weekStart: CalendarDate,
        comicBookId: ComicBookId,
    ) {
        skips(weekStart).update { if (comicBookId in it) it - comicBookId else it + comicBookId }
    }
}

/** Which scans are linked to which comic by hand (FIX-93). Set [error] to make every change fail. */
class FakeComicBookCollectionLinkRepository : ComicBookCollectionLinkRepository {
    val links = mutableMapOf<ComicBookCollectionEntryId, ComicBookId>()

    /** Links sent, for a test that a second tap sends nothing. */
    var linkCount = 0
    var error: ApplicationError? = null

    /** When set, links wait on it, so a test can look at the state mid-link. */
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun linkComicBookCollectionEntry(
        entryId: ComicBookCollectionEntryId,
        comicBookId: ComicBookId,
    ): Result<Unit> {
        linkCount++
        gate?.await()
        error?.let { return Result.Failure(it) }
        links[entryId] = comicBookId
        return Result.Success(Unit)
    }

    override suspend fun unlinkComicBookCollectionEntry(entryId: ComicBookCollectionEntryId): Result<Unit> {
        error?.let { return Result.Failure(it) }
        links -= entryId
        return Result.Success(Unit)
    }
}

/** Runs every step of a task in turn, except those after [stopAfter] of them, as if it was stopped then (FEAT-52). */
class FakeAsyncTaskRunnerRepository : AsyncTaskRunnerRepository {
    /** (kind, subject, steps) for every task run. */
    val runs = mutableListOf<Triple<AsyncTaskKind, String?, Int>>()
    var stopAfter = Int.MAX_VALUE

    override suspend fun <T, R> runEach(
        kind: AsyncTaskKind,
        subject: String?,
        items: Collection<T>,
        step: suspend (T) -> Result<R>,
    ): Map<T, Result<R>> {
        runs += Triple(kind, subject, items.size)
        return items.take(stopAfter).associateWith { step(it) }
    }
}
