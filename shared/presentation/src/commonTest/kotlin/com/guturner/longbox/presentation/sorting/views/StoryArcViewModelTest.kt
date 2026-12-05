package com.guturner.longbox.presentation.sorting.views

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.sorting.entities.StoryArc
import com.guturner.longbox.domain.sorting.usecases.LookupStoryArcInCatalogUseCase
import com.guturner.longbox.presentation.MockComicBookCatalogRepository
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.toUiMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class StoryArcViewModelTest {

    private val theZoo = StoryArc(StoryArcId(6), "The Zoo", "Batman's first arc in the Absolute Universe.", null)
    private val catalogRepository = MockComicBookCatalogRepository().apply { storyArcs += theZoo }

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(storyArcId: StoryArcId = theZoo.id) =
        StoryArcViewModel(storyArcId, LookupStoryArcInCatalogUseCase(catalogRepository))

    @Test
    fun testLoadsStoryArcFromCatalog() = runTest {
        // Given / When
        val vm = viewModel()

        // Then
        assertEquals(Loadable.Ready(theZoo), vm.storyArc.value)
        assertEquals(listOf(theZoo.id), catalogRepository.storyArcLookups)
    }

    @Test
    fun testShowsLoadingWhileLookupIsInFlight() = runTest {
        // Given
        val gate = CompletableDeferred<Unit>()
        catalogRepository.lookupGate = gate

        // When
        val vm = viewModel()

        // Then
        assertEquals(Loadable.Loading, vm.storyArc.value)
        gate.complete(Unit)
        testScheduler.runCurrent()
        assertEquals(Loadable.Ready(theZoo), vm.storyArc.value)
    }

    @Test
    fun testUnknownStoryArcShowsNotFound() = runTest {
        // Given / When
        val vm = viewModel(StoryArcId(404))

        // Then
        assertEquals(Loadable.Failed(ApplicationError.NotFound.toUiMessage()), vm.storyArc.value)
    }

    @Test
    fun testLookupFailureShowsMessage() = runTest {
        // Given
        catalogRepository.lookupError = ApplicationError.Offline

        // When
        val vm = viewModel()

        // Then
        assertEquals(Loadable.Failed(ApplicationError.Offline.toUiMessage()), vm.storyArc.value)
    }
}
