package com.guturner.longbox.presentation.tagging.views

import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.collecting.usecases.RefreshComicBookCollectionUseCase
import com.guturner.longbox.domain.collecting.usecases.ToggleUserStoryArcUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.constants.UserStoryArcSortField
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort
import com.guturner.longbox.presentation.FakeComicBookCollectionRepository
import com.guturner.longbox.presentation.FakeUserStoryArcRepository
import com.guturner.longbox.presentation.Fixtures
import com.guturner.longbox.presentation.common.UiMessage
import com.guturner.longbox.presentation.tagging.states.ArcAttachment
import com.guturner.longbox.presentation.tagging.states.UserStoryArcRow
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** FEAT-33: the arcs list, and attaching arcs to comics. */
@OptIn(ExperimentalCoroutinesApi::class)
class UserStoryArcsViewModelTest {

    private val collection = FakeComicBookCollectionRepository()
    private val arcs = FakeUserStoryArcRepository(collection)
    private lateinit var viewModel: UserStoryArcsViewModel
    private val mainDispatcher = UnconfinedTestDispatcher()

    /** Subscribes to the state the way the screen does: it's WhileSubscribed, so without one it never leaves its initial value. */
    private lateinit var screen: Job

    private val knightfall = UserStoryArc(UserStoryArcId("k"), "Knightfall", catalogId = StoryArcId(42))
    private val readingOrder = UserStoryArc(UserStoryArcId("r"), "Reading order")

    private val e1 = ComicBookCollectionEntryId("e1")
    private val e2 = ComicBookCollectionEntryId("e2")

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(mainDispatcher)
        arcs.arcs.value = listOf(knightfall, readingOrder)
        val inKnightfall = Fixtures.comicBook(1, Fixtures.dcComicBookPublisher).copy(storyArcs = listOf(StoryArcRef(StoryArcId(42), "Knightfall")))
        collection.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(e1, inKnightfall).copy(userStoryArcs = listOf(readingOrder.ref)),
            Fixtures.comicBookCollectionEntry(e2, Fixtures.comicBook(2, Fixtures.dcComicBookPublisher)).copy(userStoryArcs = listOf(knightfall.ref)),
        )
        viewModel = UserStoryArcsViewModel(
            arcs,
            collection,
            ToggleUserStoryArcUseCase(arcs, collection),
            RefreshComicBookCollectionUseCase(collection),
        )
        screen = CoroutineScope(mainDispatcher).launch { viewModel.state.collect {} }
    }

    @AfterTest
    fun tearDown() {
        screen.cancel()
        Dispatchers.resetMain()
    }

    @Test
    fun testTheListCountsMetronsComicsAndOnesAttachedByHand() {
        // Then: Knightfall has e1 by Metron and e2 by hand; the reading order has e1
        assertEquals(listOf(UserStoryArcRow(knightfall, 2), UserStoryArcRow(readingOrder, 1)), viewModel.state.value.rows)
        assertEquals(1, arcs.refreshCount)
    }

    @Test
    fun testTheListIsInTheOrderTheUserCallsTheArcs() {
        // Given: the repository has them by catalog name, but the reading order's alias files it first
        val filedFirst = readingOrder.copy(alias = "1.1 - Reading order")

        // When
        arcs.arcs.value = listOf(knightfall, filedFirst)

        // Then
        assertEquals(listOf(filedFirst, knightfall), viewModel.state.value.rows.map { it.arc })
        assertEquals(listOf(filedFirst, knightfall), viewModel.state.value.choicesFor(listOf(e1)).map { it.arc })
    }

    @Test
    fun testTheListFollowsTheChosenSort() {
        // Given: the reading order's alias files it first by alias
        val filedFirst = readingOrder.copy(alias = "1.1 - Reading order")
        arcs.arcs.value = listOf(knightfall, filedFirst)

        val byName = UserStoryArcSort(UserStoryArcSortField.NAME)

        // When
        viewModel.sortBy(byName)

        // Then: by its own name it comes after Knightfall, and the order is saved for every device
        assertEquals(listOf(knightfall, filedFirst), viewModel.state.value.rows.map { it.arc })
        assertEquals(byName, viewModel.state.value.sort)
        assertEquals(byName, arcs.sort.value)
    }

    @Test
    fun testASortChosenOnAnotherDeviceShows() {
        // When
        arcs.sort.value = UserStoryArcSort(UserStoryArcSortField.ALIAS, ascending = false)

        // Then
        assertEquals(listOf(readingOrder, knightfall), viewModel.state.value.rows.map { it.arc })
    }

    @Test
    fun testASortThatCantBeSavedSaysWhy() {
        // Given
        arcs.error = ApplicationError.Offline

        // When
        viewModel.sortBy(UserStoryArcSort(UserStoryArcSortField.NAME, ascending = false))

        // Then
        assertEquals(UiMessage("Can't reach the server. Is Tailscale connected?"), viewModel.state.value.message)
        assertEquals(UserStoryArcSort.DEFAULT, viewModel.state.value.sort)
    }

    @Test
    fun testARefreshThatFailsSaysWhy() {
        // Given
        arcs.error = ApplicationError.Offline

        // When
        viewModel.refresh()

        // Then
        assertEquals(UiMessage("Can't reach the server. Is Tailscale connected?"), viewModel.state.value.message)
        viewModel.dismissMessage()
        assertNull(viewModel.state.value.message)
    }

    @Test
    fun testTheSheetShowsWhichArcsTheComicsHave() {
        // Then
        val choices = viewModel.state.value.choicesFor(listOf(e1, e2)).associate { it.arc.name to it.attachment }
        assertEquals(mapOf("Knightfall" to ArcAttachment.SOME, "Reading order" to ArcAttachment.SOME), choices)
        assertEquals(ArcAttachment.ALL, viewModel.state.value.choicesFor(listOf(e1)).single { it.arc == readingOrder }.attachment)
        assertEquals(ArcAttachment.NONE, viewModel.state.value.choicesFor(listOf(e1)).single { it.arc == knightfall }.attachment)
        assertTrue(viewModel.state.value.choicesFor(emptyList()).all { it.attachment == ArcAttachment.NONE })
    }

    @Test
    fun testBadgesShowEveryArcOnTheListAComicIsIn() {
        // Given
        val (inKnightfallByMetron, inKnightfallByHand) = collection.entries.value

        // Then: e1 is in Knightfall by Metron and in the reading order by hand
        assertEquals(listOf(knightfall, readingOrder), viewModel.state.value.arcsOn(inKnightfallByMetron))
        assertEquals(listOf(knightfall), viewModel.state.value.arcsOn(inKnightfallByHand))
        assertTrue(viewModel.state.value.arcsOn(Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("e3"))).isEmpty())
    }

    @Test
    fun testToggleAttachesTheArcThenTakesItOffAgain() {
        // Given
        fun knightfallOnE1() = viewModel.state.value.choicesFor(listOf(e1)).single { it.arc == knightfall }.attachment

        // When
        viewModel.toggle(knightfall.id, listOf(e1))

        // Then: shown on the comic straight away
        assertEquals(ArcAttachment.ALL, knightfallOnE1())
        assertTrue(viewModel.state.value.busyArcIds.isEmpty())

        // When
        viewModel.toggle(knightfall.id, listOf(e1))

        // Then
        assertEquals(ArcAttachment.NONE, knightfallOnE1())
    }

    @Test
    fun testAnArcIsBusyWhileItsBeingAttached() {
        // Given
        val gate = CompletableDeferred<Unit>()
        arcs.attachGate = gate

        // When
        viewModel.toggle(knightfall.id, listOf(e1))

        // Then
        assertEquals(setOf(knightfall.id), viewModel.state.value.busyArcIds)
        gate.complete(Unit)
        assertTrue(viewModel.state.value.busyArcIds.isEmpty())
    }

    @Test
    fun testAToggleThatFailsSaysWhyAndSkipsTheRefresh() {
        // Given
        arcs.error = ApplicationError.Offline
        val before = collection.refreshCount

        // When
        viewModel.toggle(knightfall.id, listOf(e1))

        // Then
        assertEquals(UiMessage("Can't reach the server. Is Tailscale connected?"), viewModel.state.value.message)
        assertEquals(before, collection.refreshCount)
    }

    @Test
    fun testOnDoneRunsOnceTheArcIsSaved() {
        // Given: the save is slow to come back (FIX-94)
        val gate = CompletableDeferred<Unit>()
        arcs.attachGate = gate
        var done = 0

        // When
        viewModel.toggle(knightfall.id, listOf(e1, e2)) { done++ }

        // Then: not while it's saving, and once after
        assertEquals(0, done)
        gate.complete(Unit)
        assertEquals(1, done)
    }

    @Test
    fun testOnDoneDoesNotRunWhenTheToggleFails() {
        // Given
        arcs.error = ApplicationError.Offline
        var done = 0

        // When
        viewModel.toggle(knightfall.id, listOf(e1)) { done++ }

        // Then: the comics stay picked, to try again
        assertEquals(0, done)
    }

    @Test
    fun testOnDoneDoesNotRunWithNoComics() {
        // Given
        var done = 0

        // When
        viewModel.toggle(knightfall.id, emptyList()) { done++ }

        // Then
        assertEquals(0, done)
    }

    @Test
    fun testToggleWithNoComicsDoesNothing() {
        // When
        viewModel.toggle(knightfall.id, emptyList())

        // Then
        assertTrue(viewModel.state.value.busyArcIds.isEmpty())
        assertNull(viewModel.state.value.message)
    }

    @Test
    fun testDeleteTakesTheArcOffTheListAndRefreshes() {
        // Given
        val before = collection.refreshCount

        // When
        viewModel.delete(readingOrder)

        // Then
        assertEquals(listOf(knightfall), viewModel.state.value.rows.map { it.arc })
        assertTrue(collection.refreshCount > before)
        assertEquals(UiMessage("Removed Reading order from your arcs.", isError = false), viewModel.state.value.message)
    }

    @Test
    fun testADeleteThatFailsSaysWhy() {
        // Given
        arcs.error = ApplicationError.Offline

        // When
        viewModel.delete(readingOrder)

        // Then
        assertEquals(UiMessage("Can't reach the server. Is Tailscale connected?"), viewModel.state.value.message)
        assertEquals(2, viewModel.state.value.rows.size)
    }
}
