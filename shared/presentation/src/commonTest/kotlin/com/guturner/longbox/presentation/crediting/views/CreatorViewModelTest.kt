package com.guturner.longbox.presentation.crediting.views

import com.guturner.longbox.domain.collecting.entities.CalendarDate
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.crediting.entities.ComicBookCreator
import com.guturner.longbox.domain.crediting.usecases.LookupComicBookCreatorInCatalogUseCase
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
class CreatorViewModelTest {

    private val scottSnyder = ComicBookCreator(ComicBookCreatorId(4), "Scott Snyder", "Writer of Absolute Batman.", null, CalendarDate(1976, 1, 1), null)
    private val catalogRepository = MockComicBookCatalogRepository().apply { creators += scottSnyder }

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(creatorId: ComicBookCreatorId = scottSnyder.id) =
        CreatorViewModel(creatorId, LookupComicBookCreatorInCatalogUseCase(catalogRepository))

    @Test
    fun testLoadsCreatorFromCatalog() = runTest {
        // Given / When
        val vm = viewModel()

        // Then
        assertEquals(Loadable.Ready(scottSnyder), vm.comicBookCreator.value)
        assertEquals(listOf(scottSnyder.id), catalogRepository.creatorLookups)
    }

    @Test
    fun testShowsLoadingWhileLookupIsInFlight() = runTest {
        // Given
        val gate = CompletableDeferred<Unit>()
        catalogRepository.lookupGate = gate

        // When
        val vm = viewModel()

        // Then
        assertEquals(Loadable.Loading, vm.comicBookCreator.value)
        gate.complete(Unit)
        testScheduler.runCurrent()
        assertEquals(Loadable.Ready(scottSnyder), vm.comicBookCreator.value)
    }

    @Test
    fun testUnknownCreatorShowsNotFound() = runTest {
        // Given / When
        val vm = viewModel(ComicBookCreatorId(404))

        // Then
        assertEquals(Loadable.Failed(ApplicationError.NotFound.toUiMessage()), vm.comicBookCreator.value)
    }

    @Test
    fun testLookupFailureShowsMessage() = runTest {
        // Given
        catalogRepository.lookupError = ApplicationError.RateLimited(retryAfterSeconds = 120)

        // When
        val vm = viewModel()

        // Then
        assertEquals(Loadable.Failed(ApplicationError.RateLimited(retryAfterSeconds = 120).toUiMessage()), vm.comicBookCreator.value)
    }
}
