package com.guturner.longbox.presentation.tagging.views

import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.collecting.usecases.LookupStoryArcInCatalogUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.constants.UserStoryArcColor
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.domain.tagging.usecases.SaveUserStoryArcUseCase
import com.guturner.longbox.presentation.Fixtures
import com.guturner.longbox.presentation.MockComicBookCatalogRepository
import com.guturner.longbox.presentation.MockComicBookCatalogSearchRepository
import com.guturner.longbox.presentation.MockComicBookCollectionRepository
import com.guturner.longbox.presentation.MockUserStoryArcRepository
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.UiMessage
import com.guturner.longbox.presentation.tagging.states.StoryArcBuilderStep
import com.guturner.longbox.presentation.tagging.states.StoryArcSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** FEAT-33: the "add an arc" builder: one of Metron's, or one of your own. */
@OptIn(ExperimentalCoroutinesApi::class)
class StoryArcBuilderViewModelTest {

    private val search = MockComicBookCatalogSearchRepository()
    private val catalog = MockComicBookCatalogRepository()
    private val arcs = MockUserStoryArcRepository()
    private val collection = MockComicBookCollectionRepository()
    private lateinit var viewModel: StoryArcBuilderViewModel

    private val knightfallRef = StoryArcRef(StoryArcId(42), "Knightfall")
    private val knightfall = StoryArc(StoryArcId(42), "Knightfall", "Bane breaks the Bat.", "https://static.metron.cloud/k.jpg")
    private val zeroYear = StoryArcRef(StoryArcId(7), "Zero Year")

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        search.storyArcs += listOf(knightfallRef, StoryArcRef(StoryArcId(43), "Knightquest"))
        catalog.storyArcs += knightfall
        viewModel =
            StoryArcBuilderViewModel(search, LookupStoryArcInCatalogUseCase(catalog), SaveUserStoryArcUseCase(arcs), arcs, collection, searchDebounceMillis = 0)
    }

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun testOpensOnTheFirstStepWithNothingToSave() {
        // Given: as the app builds it, with the usual pause before searching
        val builder = StoryArcBuilderViewModel(search, LookupStoryArcInCatalogUseCase(catalog), SaveUserStoryArcUseCase(arcs), arcs, collection)

        // Then
        assertEquals(StoryArcBuilderStep.CHOOSE, builder.state.value.step)
        assertFalse(builder.state.value.canSave)
        assertEquals(300L, StoryArcBuilderViewModel.SEARCH_DEBOUNCE_MILLIS)
    }

    @Test
    fun testSuggestsArcsYourComicsAreInThatArentSavedYet() {
        // Given
        val comic = Fixtures.comicBook(1, Fixtures.dcComicBookPublisher).copy(storyArcs = listOf(zeroYear, knightfallRef))

        // When
        collection.entries.value = listOf(Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("e1"), comic))
        arcs.arcs.value = listOf(UserStoryArc(UserStoryArcId("k"), "Knightfall", catalogId = StoryArcId(42)))

        // Then
        assertEquals(listOf(zeroYear), viewModel.state.value.suggested)
        assertEquals(setOf(StoryArcId(42)), viewModel.state.value.savedCatalogIds)
    }

    @Test
    fun testSearchesMetronOnceTwoLettersAreTyped() {
        // When
        viewModel.updateQuery("k")
        val afterOne = viewModel.state.value.results
        viewModel.updateQuery(" knight ")

        // Then
        assertEquals(Loadable.Ready(emptyList()), afterOne)
        assertEquals(listOf("knight"), search.storyArcQueries)
        assertEquals(Loadable.Ready(listOf(knightfallRef, StoryArcRef(StoryArcId(43), "Knightquest"))), viewModel.state.value.results)
    }

    @Test
    fun testASearchThatFailsSaysWhy() {
        // Given
        search.searchError = ApplicationError.Offline

        // When
        viewModel.updateQuery("knight")

        // Then
        assertEquals(Loadable.Failed(UiMessage("Can't reach the server. Is Tailscale connected?")), viewModel.state.value.results)
    }

    @Test
    fun testChoosingAMetronArcFillsInItsFields() {
        // When
        viewModel.selectCatalogArc(knightfallRef)

        // Then
        val state = viewModel.state.value
        assertEquals(StoryArcBuilderStep.DETAILS, state.step)
        assertEquals(StoryArcSource.CATALOG, state.source)
        assertEquals(Loadable.Ready(knightfall), state.catalogArc)
        assertEquals(
            UserStoryArcDraft("Knightfall", "Bane breaks the Bat.", "https://static.metron.cloud/k.jpg", catalogId = StoryArcId(42)),
            state.draft.trimmed(),
        )
        assertTrue(state.canSave)
    }

    @Test
    fun testAMetronArcCanBeSavedEvenIfItsDetailsDontLoad() {
        // Given
        catalog.lookupError = ApplicationError.Offline

        // When
        viewModel.selectCatalogArc(knightfallRef)

        // Then: saved with the name from the search
        assertTrue(viewModel.state.value.catalogArc is Loadable.Failed)
        assertEquals("Knightfall", viewModel.state.value.name)
        assertTrue(viewModel.state.value.canSave)
    }

    @Test
    fun testDetailsForAnArcNoLongerChosenAreIgnored() {
        // Given: Knightfall's details are slow, and the user goes back and starts their own
        val gate = CompletableDeferred<Unit>()
        catalog.lookupGate = gate
        viewModel.selectCatalogArc(knightfallRef)
        viewModel.back()
        viewModel.startCustomArc()

        // When
        gate.complete(Unit)

        // Then
        assertEquals("", viewModel.state.value.description)
        assertNull(viewModel.state.value.catalogId)
    }

    @Test
    fun testSavingAMetronArcAddsItWithItsColour() {
        // Given
        viewModel.selectCatalogArc(knightfallRef)
        viewModel.chooseColor(UserStoryArcColor.RED)

        // When
        viewModel.save()

        // Then
        val saved = arcs.arcs.value.single()
        assertEquals(StoryArcId(42), saved.catalogId)
        assertEquals(UserStoryArcColor.RED, saved.color)
        assertEquals("Bane breaks the Bat.", saved.description)
        assertTrue(viewModel.state.value.isDone)
    }

    @Test
    fun testAnArcOfYourOwnStartsFromWhatWasTyped() {
        // Given
        viewModel.updateQuery("Batman reading order ")

        // When
        viewModel.startCustomArc()
        viewModel.updateDescription("Every Batman comic, in order.")
        viewModel.updateImageUrl("https://example.com/bat.png")
        viewModel.chooseColor(UserStoryArcColor.VIOLET)
        viewModel.save()

        // Then
        assertEquals(
            UserStoryArc(
                UserStoryArcId("arc-1"),
                "Batman reading order",
                "Every Batman comic, in order.",
                "https://example.com/bat.png",
                UserStoryArcColor.VIOLET,
            ),
            arcs.arcs.value.single(),
        )
    }

    @Test
    fun testAnArcThatCantBeSavedYetIsntSent() {
        // Given
        viewModel.startCustomArc()
        viewModel.updateName("Mine")
        viewModel.updateImageUrl("not a link")

        // When
        viewModel.save()

        // Then
        assertEquals("The image has to be a web address (https://…).", viewModel.state.value.problem)
        assertFalse(viewModel.state.value.canSave)
        assertTrue(arcs.arcs.value.isEmpty())
    }

    @Test
    fun testASaveTheServerRefusesSaysWhyAndStaysOpen() {
        // Given
        arcs.error = ApplicationError.InvalidInput("That arc is already in your arcs, or you have one with that name.")
        viewModel.startCustomArc()
        viewModel.updateName("Mine")

        // When
        viewModel.save()

        // Then
        assertEquals(UiMessage("That arc is already in your arcs, or you have one with that name."), viewModel.state.value.message)
        assertFalse(viewModel.state.value.isDone)
        assertFalse(viewModel.state.value.isSaving)
    }

    @Test
    fun testEditingAnArcSavesChangesToIt() {
        // Given
        val mine = UserStoryArc(UserStoryArcId("m"), "Reading order", "Old.", color = UserStoryArcColor.BLUE)
        arcs.arcs.value = listOf(mine)

        // When
        viewModel.startEditing(mine)
        val opened = viewModel.state.value
        viewModel.updateName("Bat reading order")
        viewModel.save()

        // Then
        assertEquals(StoryArcBuilderStep.DETAILS, opened.step)
        assertEquals(StoryArcSource.CUSTOM, opened.source)
        assertEquals("Old.", opened.description)
        assertEquals(listOf(UserStoryArc(mine.id, "Bat reading order", "Old.", color = UserStoryArcColor.BLUE)), arcs.arcs.value)
    }

    @Test
    fun testEditingASavedMetronArcKeepsItsCatalogId() {
        // Given
        val saved = UserStoryArc(UserStoryArcId("k"), "Knightfall", catalogId = StoryArcId(42))
        arcs.arcs.value = listOf(saved)

        // When
        viewModel.startEditing(saved)
        viewModel.chooseColor(UserStoryArcColor.GREEN)
        viewModel.save()

        // Then
        assertEquals(StoryArcSource.CATALOG, viewModel.state.value.source)
        assertEquals(saved.copy(color = UserStoryArcColor.GREEN), arcs.arcs.value.single())
    }

    @Test
    fun testAMetronArcCanBeSavedWithAnAlias() {
        // Given (FEAT-46)
        viewModel.selectCatalogArc(knightfallRef)
        viewModel.updateAlias("  Bane Saga ")

        // When
        viewModel.save()

        // Then: the arc keeps the catalog's name
        val saved = arcs.arcs.value.single()
        assertEquals("Knightfall", saved.name)
        assertEquals("Bane Saga", saved.alias)
    }

    @Test
    fun testEditingAnArcShowsAndChangesItsAlias() {
        // Given
        val saved = UserStoryArc(UserStoryArcId("k"), "Knightfall", catalogId = StoryArcId(42), alias = "Bane Saga")
        arcs.arcs.value = listOf(saved)

        // When
        viewModel.startEditing(saved)
        val opened = viewModel.state.value
        viewModel.updateAlias("")
        viewModel.save()

        // Then: a cleared alias is no alias
        assertEquals("Bane Saga", opened.alias)
        assertEquals(saved.copy(alias = null), arcs.arcs.value.single())
    }

    @Test
    fun testChoosingAMetronArcAlreadyOnTheListEditsIt() {
        // Given: added for the user because one of their comics is in it (FEAT-46)
        val saved = UserStoryArc(UserStoryArcId("k"), "Knightfall", catalogId = StoryArcId(42), color = UserStoryArcColor.RED, alias = "Bane Saga")
        arcs.arcs.value = listOf(saved)

        // When
        viewModel.selectCatalogArc(knightfallRef)

        // Then
        assertEquals(saved.id, viewModel.state.value.editingId)
        assertEquals("Bane Saga", viewModel.state.value.alias)
        assertEquals(UserStoryArcColor.RED, viewModel.state.value.color)
        assertTrue(viewModel.state.value.canSave)
    }

    @Test
    fun testAnAliasTooLongCantBeSaved() {
        // Given
        viewModel.selectCatalogArc(knightfallRef)

        // When
        viewModel.updateAlias("a".repeat(101))

        // Then
        assertEquals("Aliases are up to 100 characters.", viewModel.state.value.problem)
        assertFalse(viewModel.state.value.canSave)
    }

    @Test
    fun testBackAndStartBeginAgain() {
        // Given
        viewModel.updateQuery("knight")
        viewModel.selectCatalogArc(knightfallRef)
        viewModel.chooseColor(UserStoryArcColor.RED)
        viewModel.updateAlias("Bane Saga")

        // When
        viewModel.back()
        val afterBack = viewModel.state.value
        viewModel.start()

        // Then: back keeps the search; start clears it
        assertEquals(StoryArcBuilderStep.CHOOSE, afterBack.step)
        assertEquals("knight", afterBack.query)
        assertNull(afterBack.color)
        assertEquals("", afterBack.alias)
        assertEquals("", viewModel.state.value.query)
        assertFalse(viewModel.state.value.canSave)
    }
}
