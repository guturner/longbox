package com.guturner.longbox.presentation.crediting.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.collecting.usecases.LookupComicBookCreatorInCatalogUseCase
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.crediting.entities.ComicBookCreator
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.toLoadable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class CreatorViewModel(
    private val comicBookCreatorId: ComicBookCreatorId,
    private val lookupComicBookCreatorInCatalogUseCase: LookupComicBookCreatorInCatalogUseCase,
) : ViewModel() {
    private val comicBookCreatorState = MutableStateFlow<Loadable<ComicBookCreator>>(Loadable.Loading)
    val comicBookCreator: StateFlow<Loadable<ComicBookCreator>> = comicBookCreatorState.asStateFlow()

    init {
        viewModelScope.launch { comicBookCreatorState.value = lookupComicBookCreatorInCatalogUseCase(comicBookCreatorId).toLoadable() }
    }
}
