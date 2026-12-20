package com.guturner.longbox.presentation.collecting.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookAlias
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.collecting.usecases.LookupComicBookInCatalogUseCase
import com.guturner.longbox.domain.collecting.usecases.LookupStoryArcInCatalogUseCase
import com.guturner.longbox.domain.collecting.usecases.SaveComicBookAliasUseCase
import com.guturner.longbox.domain.collecting.usecases.UnlinkComicBookUseCase
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.PullListTracking
import com.guturner.longbox.domain.pulling.repositories.PullListRepository
import com.guturner.longbox.domain.pulling.usecases.AddToPullListUseCase
import com.guturner.longbox.domain.pulling.usecases.RemoveFromPullListUseCase
import com.guturner.longbox.presentation.collecting.states.ComicBookAliasEditorState
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.UiMessage
import com.guturner.longbox.presentation.common.toLoadable
import com.guturner.longbox.presentation.common.toUiMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ComicBookDetailViewModel(
    private val comicBookId: ComicBookId,
    private val lookupComicBookInCatalogUseCase: LookupComicBookInCatalogUseCase,
    comicBookCollectionRepository: ComicBookCollectionRepository,
    /** The pull list, for the Pull List section's toggles (FEAT-45); null hides them. */
    private val pullListRepository: PullListRepository? = null,
    /** Looks an arc up when it's expanded on the page (FEAT-45); null shows names only. */
    private val lookupStoryArcInCatalogUseCase: LookupStoryArcInCatalogUseCase? = null,
    /** Undoes a link made by hand (FIX-93); null hides Unlink. */
    private val unlinkComicBookUseCase: UnlinkComicBookUseCase? = null,
    /** Saves the user's own title and issue number for the comic (FEAT-48); null hides the pencil. */
    private val saveComicBookAliasUseCase: SaveComicBookAliasUseCase? = null,
    /** Changes to the pull list go through use cases; [pullListRepository] is only read. */
    private val addToPullListUseCase: AddToPullListUseCase? = pullListRepository?.let(::AddToPullListUseCase),
    private val removeFromPullListUseCase: RemoveFromPullListUseCase? = pullListRepository?.let(::RemoveFromPullListUseCase),
) : ViewModel() {

    private val comicBookState = MutableStateFlow<Loadable<ComicBook>>(Loadable.Loading)
    val comicBook: StateFlow<Loadable<ComicBook>> = comicBookState.asStateFlow()

    /** Copies of this issue the user owns (e.g. Cover A and a variant). */
    val ownedCopies: StateFlow<List<ComicBookCollectionEntry>> = comicBookCollectionRepository.observeComicBookCollectionEntries()
        .map { entries -> entries.filter { it.comicBook?.id == comicBookId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Whether this issue's series, or the issue alone, is on the pull list; null until the comic loads, or with no pull list. */
    val pullListTracking: StateFlow<PullListTracking?> = combine(comicBook, pullListRepository?.observePullList() ?: flowOf(null)) { comic, pullList ->
        val loaded = (comic as? Loadable.Ready)?.value
        if (loaded == null || pullList == null) null else PullListTracking.of(loaded, pullList)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The user's own title and issue number for this comic (FEAT-48), as their copies have it; none without copies. */
    val alias: StateFlow<ComicBookAlias> = ownedCopies
        .map { copies -> copies.firstOrNull { !it.alias.isEmpty }?.alias ?: ComicBookAlias.NONE }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ComicBookAlias.NONE)

    /** Whether the alias can be changed here: it goes with the user's copies, so only of a comic they own. */
    val canEditAlias: Boolean get() = saveComicBookAliasUseCase != null

    private val aliasEditorState = MutableStateFlow<ComicBookAliasEditorState?>(null)

    /** The alias editor while it's open (FEAT-48); null when closed. */
    val aliasEditor: StateFlow<ComicBookAliasEditorState?> = aliasEditorState.asStateFlow()

    private val storyArcsState = MutableStateFlow<Map<StoryArcId, Loadable<StoryArc>>>(emptyMap())

    /** The arcs expanded on the page so far, as they load. */
    val storyArcs: StateFlow<Map<StoryArcId, Loadable<StoryArc>>> = storyArcsState.asStateFlow()

    private val messageState = MutableStateFlow<UiMessage?>(null)

    /** Why the last Unlink failed, until it's shown (FIX-93). */
    val message: StateFlow<UiMessage?> = messageState.asStateFlow()

    init {
        load()
    }

    /**
     * Undoes the link [copy] was filed by (FIX-93): its copies with that barcode go back to Metron for a lookup, which
     * finds them once Metron's data is fixed.
     */
    fun unlink(copy: ComicBookCollectionEntry) {
        val unlinkComicBook = unlinkComicBookUseCase ?: return
        viewModelScope.launch {
            val result = unlinkComicBook(copy.id)
            if (result is Result.Failure) messageState.value = result.error.toUiMessage()
        }
    }

    fun messageShown() {
        messageState.value = null
    }

    fun load() {
        viewModelScope.launch {
            comicBookState.value = Loadable.Loading
            comicBookState.value = lookupComicBookInCatalogUseCase(comicBookId).toLoadable()
        }
    }

    /** Puts this issue's whole series on the pull list, or takes it off. */
    fun setSeriesTracked(tracked: Boolean) = change(tracked, PullListTracking::seriesEntry)

    /** Puts just this issue on the pull list, or takes it off. */
    fun setIssueTracked(tracked: Boolean) = change(tracked, PullListTracking::issueEntry)

    /** Looks [id] up the first time its arc is expanded, or again after a failure. */
    fun loadStoryArc(id: StoryArcId) {
        val lookUp = lookupStoryArcInCatalogUseCase ?: return
        if (storyArcsState.value[id] is Loadable.Ready || storyArcsState.value[id] == Loadable.Loading) return
        storyArcsState.update { it + (id to Loadable.Loading) }
        viewModelScope.launch {
            val found = lookUp(id).toLoadable()
            storyArcsState.update { it + (id to found) }
        }
    }

    /** Opens the alias editor on the alias as it stands. */
    fun editAlias() {
        if (saveComicBookAliasUseCase == null) return
        aliasEditorState.value = ComicBookAliasEditorState.of(alias.value)
    }

    fun setAliasTitle(title: String) = aliasEditorState.update { it?.copy(title = title, message = null) }

    fun setAliasIssueNumber(issueNumber: String) = aliasEditorState.update { it?.copy(issueNumber = issueNumber, message = null) }

    fun closeAliasEditor() {
        aliasEditorState.value = null
    }

    /** Saves the alias as typed for every device; the editor closes once it's saved, or says why it couldn't be. */
    fun saveAlias() = saveAlias { it.alias }

    /** Takes the alias off, so the comic sorts by the catalog's title and number again. */
    fun clearAlias() = saveAlias { ComicBookAlias.NONE }

    private fun saveAlias(aliasOf: (ComicBookAliasEditorState) -> ComicBookAlias) {
        val save = saveComicBookAliasUseCase ?: return
        val editor = aliasEditorState.value ?: return
        val comic = (comicBook.value as? Loadable.Ready)?.value ?: return
        if (editor.isSaving) return
        aliasEditorState.value = editor.copy(isSaving = true, message = null)
        viewModelScope.launch {
            when (val result = save(comic, aliasOf(editor))) {
                is Result.Success -> aliasEditorState.value = null
                is Result.Failure -> aliasEditorState.update { it?.copy(isSaving = false, message = result.error.toUiMessage()) }
            }
        }
    }

    private fun change(
        tracked: Boolean,
        entryFor: (ComicBook) -> PullListEntry,
    ) {
        val add = addToPullListUseCase ?: return
        val remove = removeFromPullListUseCase ?: return
        val comic = (comicBook.value as? Loadable.Ready)?.value ?: return
        viewModelScope.launch {
            val entry = entryFor(comic)
            if (tracked) add(entry) else remove(entry)
        }
    }
}
