package com.guturner.longbox.presentation.tagging.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogSearchRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.collecting.usecases.LookupStoryArcInCatalogUseCase
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.tagging.constants.UserStoryArcColor
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.repositories.UserStoryArcRepository
import com.guturner.longbox.domain.tagging.usecases.SaveUserStoryArcUseCase
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.toLoadable
import com.guturner.longbox.presentation.common.toUiMessage
import com.guturner.longbox.presentation.tagging.states.StoryArcBuilderState
import com.guturner.longbox.presentation.tagging.states.StoryArcBuilderStep
import com.guturner.longbox.presentation.tagging.states.StoryArcSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Drives the "add an arc" builder (FEAT-33), like the pull list builder: search Metron's story arcs
 * and events and save one to the list, or make one of your own with the same fields. Each arc can
 * have a colour for its badge and an alias to sort and search by (FEAT-46). The same builder edits an arc already
 * on the list, and choosing a catalog arc that's already there (as the comics' arcs are) edits that one.
 * Searches wait for a pause in typing, and a newer search cancels an older one.
 */
class StoryArcBuilderViewModel(
    private val catalogSearchRepository: ComicBookCatalogSearchRepository,
    private val lookupStoryArcInCatalogUseCase: LookupStoryArcInCatalogUseCase,
    private val saveUserStoryArcUseCase: SaveUserStoryArcUseCase,
    userStoryArcRepository: UserStoryArcRepository,
    comicBookCollectionRepository: ComicBookCollectionRepository,
    private val searchDebounceMillis: Long = SEARCH_DEBOUNCE_MILLIS,
) : ViewModel() {

    private val mutableState = MutableStateFlow(StoryArcBuilderState())
    val state: StateFlow<StoryArcBuilderState> = mutableState.asStateFlow()

    private val catalogSearch = MutableStateFlow("")
    private var lookup: Job? = null

    /** The catalog arcs on the list, by catalog id, so choosing one of them edits it. */
    private var savedArcs: Map<StoryArcId, UserStoryArc> = emptyMap()

    init {
        viewModelScope.launch {
            combine(userStoryArcRepository.observeArcs(), comicBookCollectionRepository.observeComicBookCollectionEntries()) { arcs, entries ->
                savedArcs = arcs.mapNotNull { arc -> arc.catalogId?.let { it to arc } }.toMap()
                val saved = savedArcs.keys
                val suggested = entries.flatMap {
                    it.comicBook?.storyArcs.orEmpty()
                }.distinctBy { it.id }.filter { it.id !in saved }.sortedBy { it.name.lowercase() }
                saved to suggested
            }.collect { (saved, suggested) -> mutableState.update { it.copy(savedCatalogIds = saved, suggested = suggested) } }
        }
        viewModelScope.launch { catalogSearch.collectLatest { runCatalogSearch(it) } }
    }

    /** Opens the builder fresh, keeping only what it knows about the list. */
    fun start() {
        lookup?.cancel()
        mutableState.update { StoryArcBuilderState(suggested = it.suggested, savedCatalogIds = it.savedCatalogIds) }
        catalogSearch.value = ""
    }

    /** Opens the builder on an arc already on the list, to change it. */
    fun startEditing(arc: UserStoryArc) {
        start()
        mutableState.update {
            it.copy(
                step = StoryArcBuilderStep.DETAILS,
                source = if (arc.catalogId != null) StoryArcSource.CATALOG else StoryArcSource.CUSTOM,
                editingId = arc.id,
                name = arc.name,
                description = arc.description.orEmpty(),
                imageUrl = arc.imageUrl.orEmpty(),
                color = arc.color,
                catalogId = arc.catalogId,
                alias = arc.alias.orEmpty(),
            )
        }
    }

    fun updateQuery(query: String) {
        mutableState.update { it.copy(query = query) }
        catalogSearch.value = query
    }

    /** Step 2 for one of Metron's arcs: its own fields, filled in from the catalog. One already on the list opens to edit. */
    fun selectCatalogArc(arc: StoryArcRef) {
        savedArcs[arc.id]?.let { return startEditing(it) }
        mutableState.update {
            it.copy(
                step = StoryArcBuilderStep.DETAILS,
                source = StoryArcSource.CATALOG,
                catalogArc = Loadable.Loading,
                name = arc.name,
                description = "",
                imageUrl = "",
                catalogId = arc.id,
                alias = "",
                message = null,
            )
        }
        lookup?.cancel()
        lookup = viewModelScope.launch {
            val found = lookupStoryArcInCatalogUseCase(arc.id)
            mutableState.update { state ->
                if (state.catalogId != arc.id) return@update state
                val detail = (found as? Result.Success)?.value
                state.copy(
                    catalogArc = found.toLoadable(),
                    name = detail?.name ?: state.name,
                    description = detail?.description.orEmpty(),
                    imageUrl = detail?.imageUrl.orEmpty(),
                )
            }
        }
    }

    /** Step 2 for an arc of the user's own: a blank form. */
    fun startCustomArc() {
        lookup?.cancel()
        mutableState.update {
            it.copy(
                step = StoryArcBuilderStep.DETAILS,
                source = StoryArcSource.CUSTOM,
                catalogArc = null,
                name = it.query.trim(),
                description = "",
                imageUrl = "",
                catalogId = null,
                alias = "",
                message = null,
            )
        }
    }

    fun updateName(name: String) = mutableState.update { it.copy(name = name) }

    fun updateDescription(description: String) = mutableState.update { it.copy(description = description) }

    fun updateImageUrl(imageUrl: String) = mutableState.update { it.copy(imageUrl = imageUrl) }

    fun chooseColor(color: UserStoryArcColor?) = mutableState.update { it.copy(color = color) }

    fun updateAlias(alias: String) = mutableState.update { it.copy(alias = alias) }

    /** Back to step 1, keeping what was typed into the search. */
    fun back() {
        lookup?.cancel()
        mutableState.update { it.copy(step = StoryArcBuilderStep.CHOOSE, catalogArc = null, catalogId = null, color = null, alias = "", message = null) }
    }

    /** Saves the arc to the list (or the changes to it); the state says when it's done. */
    fun save() {
        val state = mutableState.value
        if (!state.canSave) return
        mutableState.update { it.copy(isSaving = true, message = null) }
        viewModelScope.launch {
            val result = saveUserStoryArcUseCase(state.draft, state.editingId)
            mutableState.update {
                when (result) {
                    is Result.Success -> it.copy(isSaving = false, isDone = true)
                    is Result.Failure -> it.copy(isSaving = false, message = result.error.toUiMessage())
                }
            }
        }
    }

    private suspend fun runCatalogSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.length < MIN_QUERY_LENGTH) {
            mutableState.update { it.copy(results = Loadable.Ready(emptyList())) }
            return
        }
        delay(searchDebounceMillis)
        mutableState.update { it.copy(results = Loadable.Loading) }
        val results = catalogSearchRepository.searchStoryArcs(trimmed).toLoadable()
        mutableState.update { it.copy(results = results) }
    }

    companion object {
        const val SEARCH_DEBOUNCE_MILLIS = 300L
        const val MIN_QUERY_LENGTH = 2
    }
}
