package com.guturner.longbox.presentation.pulling.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.collecting.entities.Clock
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.pulling.constants.NEW_RELEASE_PUBLISHERS
import com.guturner.longbox.domain.pulling.entities.ComicBookReleaseWeek
import com.guturner.longbox.domain.pulling.entities.WeeklyReleases
import com.guturner.longbox.domain.pulling.usecases.StreamWeeklyReleasesUseCase
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.toUiMessage
import com.guturner.longbox.presentation.pulling.states.ComicBookReleaseWeekState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ComicBookReleaseWeekViewModel(
    private val streamWeeklyReleasesUseCase: StreamWeeklyReleasesUseCase,
    comicBookCollectionRepository: ComicBookCollectionRepository,
    clock: Clock,
    /** Every publisher fetched for the week; each answered publisher with books gets a chip. */
    private val publishers: Set<String> = NEW_RELEASE_PUBLISHERS,
) : ViewModel() {

    private val mutableState = MutableStateFlow(ComicBookReleaseWeekState(ComicBookReleaseWeek.containing(clock.today())))
    val state: StateFlow<ComicBookReleaseWeekState> = mutableState.asStateFlow()

    val ownedComicBookIds: StateFlow<Set<ComicBookId>> = comicBookCollectionRepository.observeComicBookCollectionEntries()
        .map { entries -> entries.mapNotNull { it.comicBook?.id }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** The week streaming in; replaced (and cancelled) when the user moves to another week. */
    private var loadJob: Job? = null
    private var releases = WeeklyReleases()

    init {
        load(mutableState.value.week)
    }

    fun previousWeek() = load(mutableState.value.week.previous())
    fun nextWeek() = load(mutableState.value.week.next())

    fun togglePublisher(name: String) {
        mutableState.update { current ->
            val next = if (name in current.enabledPublishers) current.enabledPublishers - name else current.enabledPublishers + name
            current.copy(
                enabledPublishers = next,
                // Still waiting on the first publisher: keep showing Loading rather than an empty list.
                comicBooks = if (current.comicBooks is Loadable.Ready) Loadable.Ready(applyFilter(current.allComicBooks, next)) else current.comicBooks,
            )
        }
    }

    /** Re-requests only the publishers that failed, keeping everything already on screen. */
    fun retryFailedPublishers() {
        val failed = mutableState.value.failedPublishers
        if (failed.isEmpty() || !releases.isComplete) return
        stream(mutableState.value.week, failed, seed = releases)
    }

    private fun load(week: ComicBookReleaseWeek) {
        releases = WeeklyReleases()
        mutableState.update {
            it.copy(
                week = week,
                comicBooks = Loadable.Loading,
                allComicBooks = emptyList(),
                availablePublishers = emptyList(),
                loadingPublishers = emptySet(),
                failedPublishers = emptyList(),
            )
        }
        stream(week, loadOrder(), seed = releases)
    }

    private fun stream(
        week: ComicBookReleaseWeek,
        publishers: List<String>,
        seed: WeeklyReleases,
    ) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            streamWeeklyReleasesUseCase(week, publishers, seed).collect { snapshot ->
                releases = snapshot
                show(snapshot)
            }
        }
    }

    private fun show(snapshot: WeeklyReleases) = mutableState.update { current ->
        current.copy(
            allComicBooks = snapshot.comicBooks,
            availablePublishers = snapshot.comicBooks.map { it.publisher.name }.distinct().sorted(),
            loadingPublishers = snapshot.pending,
            failedPublishers = snapshot.failures.keys.sorted(),
            comicBooks = when {
                snapshot.loaded.isNotEmpty() -> Loadable.Ready(applyFilter(snapshot.comicBooks, current.enabledPublishers))
                !snapshot.isComplete -> Loadable.Loading
                snapshot.failures.isNotEmpty() -> Loadable.Failed(snapshot.failures.values.first().toUiMessage())
                else -> Loadable.Ready(emptyList())
            },
        )
    }

    /** Checked publishers first, so the covers the user will see arrive before the hidden ones. */
    private fun loadOrder(): List<String> {
        val enabled = mutableState.value.enabledPublishers
        return publishers.sortedWith(compareBy<String> { enabled.isNotEmpty() && it !in enabled }.thenBy { it })
    }

    private fun applyFilter(
        comics: List<ComicBook>,
        enabled: Set<String>,
    ): List<ComicBook> = comics.filter { enabled.isEmpty() || it.publisher.name in enabled }
}
