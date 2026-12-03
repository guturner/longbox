package com.guturner.longbox.presentation.collecting.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.collecting.usecases.LookupComicBookInCatalogUseCase
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.toLoadable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ComicBookDetailViewModel(
    private val comicBookId: ComicBookId,
    private val lookupComicBookInCatalogUseCase: LookupComicBookInCatalogUseCase,
    comicBookCollectionRepository: ComicBookCollectionRepository,
) : ViewModel() {

    private val comicBookState = MutableStateFlow<Loadable<ComicBook>>(Loadable.Loading)
    val comicBook: StateFlow<Loadable<ComicBook>> = comicBookState.asStateFlow()

    /** Copies of this issue the user owns (e.g. Cover A and a variant). */
    val ownedCopies: StateFlow<List<ComicBookCollectionEntry>> = comicBookCollectionRepository.observeComicBookCollectionEntries()
        .map { entries -> entries.filter { it.comicBook?.id == comicBookId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            comicBookState.value = Loadable.Loading
            comicBookState.value = lookupComicBookInCatalogUseCase(comicBookId).toLoadable()
        }
    }
}
