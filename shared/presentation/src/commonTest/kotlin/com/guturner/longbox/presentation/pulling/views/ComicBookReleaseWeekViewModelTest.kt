package com.guturner.longbox.presentation.pulling.views

import com.guturner.longbox.domain.collecting.entities.Clock
import com.guturner.longbox.domain.collecting.entities.CalendarDate
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.pulling.constants.DEFAULT_PULL_LIST_PUBLISHERS
import com.guturner.longbox.domain.pulling.usecases.LookupWeeklyPullListUseCase
import com.guturner.longbox.presentation.Fixtures
import com.guturner.longbox.presentation.MockComicBookCatalogRepository
import com.guturner.longbox.presentation.MockComicBookCollectionRepository
import com.guturner.longbox.presentation.common.Loadable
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
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ComicBookReleaseWeekViewModelTest {

    private val dcComic = Fixtures.comicBook(1, Fixtures.dcComicBookPublisher)
    private val imageComic = Fixtures.comicBook(2, Fixtures.imageComicsComicBookPublisher)
    private val dynamiteComic = Fixtures.comicBook(3, Fixtures.dynamiteEntertainmentComicBookPublisher)

    private val clock = Clock { CalendarDate(2024, 10, 2) }

    @BeforeTest
    fun setup() { Dispatchers.setMain(UnconfinedTestDispatcher()) }

    @AfterTest
    fun tearDown() { Dispatchers.resetMain() }

    private fun viewModel(comics: List<ComicBook>): ComicBookReleaseWeekViewModel {
        val useCase = LookupWeeklyPullListUseCase(MockComicBookCatalogRepository(comics), clock)
        return ComicBookReleaseWeekViewModel(useCase, MockComicBookCollectionRepository(), clock)
    }

    @Test
    fun testInitialStateShowsOnlyFollowedPublishers() = runTest {
        // Given
        val vm = viewModel(listOf(dcComic, imageComic))

        // When
        val state = vm.state.value

        // Then
        val ready = assertIs<Loadable.Ready<List<ComicBook>>>(state.comicBooks)
        assertEquals(listOf(dcComic), ready.value) // Image is not in DEFAULT_PULL_LIST_PUBLISHERS
        assertEquals(DEFAULT_PULL_LIST_PUBLISHERS, state.enabledPublishers)
    }

    @Test
    fun testAvailablePublishersListsAllFromWeek() = runTest {
        // Given
        val vm = viewModel(listOf(dcComic, imageComic, dynamiteComic))

        // When
        val available = vm.state.value.availablePublishers

        // Then
        assertTrue("DC Comics" in available)
        assertTrue("Image Comics" in available)
        assertTrue("Dynamite Entertainment" in available)
    }

    @Test
    fun testTogglePublisherRemovesItFromFilter() = runTest {
        // Given
        val vm = viewModel(listOf(dcComic, dynamiteComic))

        // When — both start enabled (both in DEFAULT_PULL_LIST_PUBLISHERS); remove DC
        vm.togglePublisher("DC Comics")
        val state = vm.state.value

        // Then
        assertFalse("DC Comics" in state.enabledPublishers)
        val ready = assertIs<Loadable.Ready<List<ComicBook>>>(state.comicBooks)
        assertEquals(listOf(dynamiteComic), ready.value)
    }

    @Test
    fun testTogglePublisherAddsItBack() = runTest {
        // Given
        val vm = viewModel(listOf(dcComic, imageComic))

        // When — add Image (not in defaults)
        vm.togglePublisher("Image Comics")
        val state = vm.state.value

        // Then
        assertTrue("Image Comics" in state.enabledPublishers)
        val ready = assertIs<Loadable.Ready<List<ComicBook>>>(state.comicBooks)
        val ids = ready.value.map { it.id }.toSet()
        assertTrue(dcComic.id in ids)
        assertTrue(imageComic.id in ids)
    }

    @Test
    fun testTogglePublisherTwiceRestoresOriginalSet() = runTest {
        // Given
        val vm = viewModel(listOf(dcComic))
        val originalEnabled = vm.state.value.enabledPublishers

        // When
        vm.togglePublisher("DC Comics")
        vm.togglePublisher("DC Comics")

        // Then
        assertEquals(originalEnabled, vm.state.value.enabledPublishers)
    }

    @Test
    fun testPublisherFilterPersistsAcrossWeekNavigation() = runTest {
        // Given
        val vm = viewModel(listOf(dcComic, imageComic))
        vm.togglePublisher("Image Comics") // add Image to the enabled set

        // When
        vm.previousWeek()

        // Then — filter carries over to the new week
        assertTrue("Image Comics" in vm.state.value.enabledPublishers)
    }
}
