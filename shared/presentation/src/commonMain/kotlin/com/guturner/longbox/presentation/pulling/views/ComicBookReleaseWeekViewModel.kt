package com.guturner.longbox.presentation.pulling.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.collecting.entities.Clock
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.pulling.entities.ComicBookReleaseWeek
import com.guturner.longbox.domain.pulling.usecases.LookupWeeklyPullListUseCase
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.toUiMessage
import com.guturner.longbox.presentation.pulling.states.ComicBookReleaseWeekState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ComicBookReleaseWeekViewModel(
    private val lookupWeeklyPullListUseCase: LookupWeeklyPullListUseCase,
    comicBookCollectionRepository: ComicBookCollectionRepository,
    clock: Clock,
) : ViewModel() {

    private val mutableState = MutableStateFlow(ComicBookReleaseWeekState(ComicBookReleaseWeek.containing(clock.today())))
    val state: StateFlow<ComicBookReleaseWeekState> = mutableState.asStateFlow()

    val ownedComicBookIds: StateFlow<Set<ComicBookId>> = comicBookCollectionRepository.observeComicBookCollectionEntries()
        .map { entries -> entries.mapNotNull { it.comicBook?.id }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    init {
        load(mutableState.value.week)
    }

    fun previousWeek() = load(mutableState.value.week.previous())
    fun nextWeek() = load(mutableState.value.week.next())

    fun togglePublisher(name: String) {
        val current = mutableState.value
        val next = if (name in current.enabledPublishers) current.enabledPublishers - name else current.enabledPublishers + name
        mutableState.value = current.copy(
            enabledPublishers = next,
            comicBooks = Loadable.Ready(applyFilter(current.allComicBooks, next)),
        )
    }

    private fun load(week: ComicBookReleaseWeek) {
        mutableState.value = mutableState.value.copy(week = week, comicBooks = Loadable.Loading, allComicBooks = emptyList())
        viewModelScope.launch {
            // Fetch unfiltered so we can populate the publisher list and re-filter client-side
            val result = lookupWeeklyPullListUseCase(week, publishers = emptySet())
            if (mutableState.value.week != week) return@launch
            val enabled = mutableState.value.enabledPublishers
            mutableState.value = mutableState.value.copy(
                allComicBooks = (result as? Result.Success)?.value ?: emptyList(),
                availablePublishers = (result as? Result.Success)
                    ?.value?.map { it.publisher.name }?.distinct()?.sorted() ?: emptyList(),
                comicBooks = when (result) {
                    is Result.Success -> Loadable.Ready(applyFilter(result.value, enabled))
                    is Result.Failure -> Loadable.Failed(result.error.toUiMessage())
                },
            )
        }
    }

    private fun applyFilter(
        comics: List<ComicBook>,
        enabled: Set<String>,
    ): List<ComicBook> = comics.filter { enabled.isEmpty() || it.publisher.name in enabled }
}
