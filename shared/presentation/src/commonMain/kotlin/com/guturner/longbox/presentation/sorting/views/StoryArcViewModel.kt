package com.guturner.longbox.presentation.sorting.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.usecases.LookupStoryArcInCatalogUseCase
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.toLoadable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class StoryArcViewModel(
    private val storyArcId: StoryArcId,
    private val lookupStoryArcInCatalogUseCase: LookupStoryArcInCatalogUseCase,
) : ViewModel() {
    private val storyArcState = MutableStateFlow<Loadable<StoryArc>>(Loadable.Loading)
    val storyArc: StateFlow<Loadable<StoryArc>> = storyArcState.asStateFlow()

    init {
        viewModelScope.launch { storyArcState.value = lookupStoryArcInCatalogUseCase(storyArcId).toLoadable() }
    }
}
