package com.guturner.longbox.ui.pulling

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.collecting.entities.Clock
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.collecting.entities.ComicBookIssueNumber
import com.guturner.longbox.domain.collecting.entities.ComicBookSeries
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogRepository
import com.guturner.longbox.domain.collecting.usecases.LookupComicBookInCatalogUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.crediting.entities.ComicBookCreator
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.matches
import com.guturner.longbox.domain.pulling.repositories.PullListRepository
import com.guturner.longbox.domain.pulling.usecases.LookupWeeklyPullListUseCase
import com.guturner.longbox.domain.scanning.constants.ComicBookBarcodeFormat
import com.guturner.longbox.presentation.pulling.views.PullListViewModel
import com.guturner.longbox.ui.ScannerContent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The pull list scanner with a real view model and a fake camera that "reads" whatever barcode it's given. */
@OptIn(ExperimentalTestApi::class)
class PullListScanScreenTest {

    private val today = CalendarDate(2024, 10, 2)

    /** As Metron's weekly releases list it: no UPC. */
    private val batman = ComicBook(
        id = ComicBookId(1),
        publisher = ComicBookPublisher(PublisherId(2), "DC Comics"),
        series = ComicBookSeries(ComicBookSeriesId(10), "Batman", "Batman", 3, 2016),
        issueNumber = ComicBookIssueNumber("150"),
        title = null,
        coverDate = null,
        storeDate = today,
        summary = null,
        coverA = ComicBookCover("Cover A", null, null),
        variantCovers = emptyList(),
        credits = emptyList(),
        storyArcs = emptyList(),
        upc = null,
    )
    private val batmanUpc = "75960609558200111"

    private val pullList = FakePullListRepository(listOf(PullListEntry.ByPublisher("DC Comics")))
    private val catalog = FakeCatalog(releases = listOf(batman), details = mapOf(batman.id to batman.copy(upc = batmanUpc)))

    private val viewModel = PullListViewModel(
        pullList,
        LookupWeeklyPullListUseCase(catalog) { today },
        Clock { today },
        LookupComicBookInCatalogUseCase(catalog),
    )

    /** Shows a button per barcode that reports it as read, plus a Close button, and the format it waits for. */
    private class FakeScanner(private val reads: Map<String, Pair<String, String?>>) : ScannerContent {
        @Composable
        override fun Content(
            format: ComicBookBarcodeFormat,
            onDetected: (mainCode: String, addOn: String?) -> Boolean,
            onClose: () -> Unit,
        ) {
            // One under another: stacked in the camera's Box, a click would land on whichever was drawn last.
            Column {
                Text("Camera waits for ${format.name}")
                reads.forEach { (label, code) -> Button(onClick = { onDetected(code.first, code.second) }) { Text(label) } }
                Button(onClick = onClose) { Text("Camera close") }
            }
        }
    }

    private val scanner = FakeScanner(
        mapOf(
            "Scan Batman" to ("759606095582" to "00111"),
            "Scan stranger" to ("123456789012" to "00111"),
        ),
    )

    @Test
    fun testScanningChecksOffAndLeavingEndsTheSession() = runComposeUiTest {
        // Given: the week has loaded, as it has whenever the pull list shows its Scan button
        runBlocking { withTimeout(5_000) { viewModel.state.first { it.hasComicBooks } } }
        var shown by mutableStateOf(true)
        var closes = 0
        setContent { if (shown) PullListScanScreen(viewModel, scanner, onClose = { closes++ }) }

        // Then: Batman's UPC, loaded from the catalog, waits in the list
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTextExists(batmanUpc) }
        onNodeWithText("0 of 1 scanned").assertIsDisplayed()

        // When: something not on the list is read
        onNodeWithText("Scan stranger").performClick()

        // Then
        onNodeWithText("Not on your pull list this week").assertIsDisplayed()

        // When: Batman is read, then read again
        onNodeWithText("Scan Batman").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTextExists("1 of 1 scanned") }
        onNodeWithText("Checked off!").assertIsDisplayed()
        onNodeWithText("Scan Batman").performClick()
        onNodeWithText("Already scanned").assertIsDisplayed()

        // Then: checked off on the pull list once, not toggled back
        assertEquals(setOf(batman.id), pullList.pickUps.value)
        assertEquals(1, pullList.toggles)

        // When: Done, then the camera's own close
        onNodeWithText("Done").performClick()
        onNodeWithText("Camera close").performClick()
        assertEquals(2, closes)

        // When: the screen goes away (back, or the route popping after Done)
        shown = false
        waitForIdle()

        // Then: the session ends and the check-off stays
        assertNull(viewModel.scanState.value)
        assertEquals(setOf(batman.id), pullList.pickUps.value)
    }

    @Test
    fun testScanBeforeItsUpcLoadsIsCheckedOffOnceItDoes() = runComposeUiTest {
        // Given: the catalog is slow to send Batman's UPC (FIX-100)
        runBlocking { withTimeout(5_000) { viewModel.state.first { it.hasComicBooks } } }
        val gate = CompletableDeferred<Unit>()
        catalog.lookupGate = gate
        setContent { PullListScanScreen(viewModel, scanner, onClose = {}) }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTextExists("Loading UPC…") }

        // When: Batman is read while it loads
        onNodeWithText("Scan Batman").performClick()

        // Then: kept, not dropped
        onNodeWithText("Got it! It'll be checked off once its UPC loads").assertIsDisplayed()
        onNodeWithText("1 scan waiting for UPCs to load").assertIsDisplayed()

        // When: the UPC arrives
        gate.complete(Unit)

        // Then: checked off without scanning again
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTextExists("1 of 1 scanned") }
        onNodeWithText("Checked off Batman (2016) #150!").assertIsDisplayed()
        assertEquals(setOf(batman.id), pullList.pickUps.value)
    }

    @Test
    fun testBarcodeFormatStartsAtTwelvePlusFiveAndCanBeSwitched() = runComposeUiTest {
        // Given
        runBlocking { withTimeout(5_000) { viewModel.state.first { it.hasComicBooks } } }
        setContent { PullListScanScreen(viewModel, scanner, onClose = {}) }

        // Then: the camera waits for a 5-digit add-on by default (FIX-101)
        onNodeWithText("12 + 5").assertIsDisplayed()
        onNodeWithText("Camera waits for UPC_WITH_5_DIGIT_ADD_ON").assertExists()

        // When: 12 + 2 is picked from the dropdown
        onNodeWithText("12 + 5").performClick()
        onNodeWithText("12 + 2 · 1970s–80s newsstand, such as Marvel").performClick()

        // Then: the camera is told, and the field shows it
        onNodeWithText("Camera waits for UPC_WITH_2_DIGIT_ADD_ON").assertExists()
        onNodeWithText("12 + 2").assertIsDisplayed()
    }

    @Test
    fun testTwoDigitAddOnScanChecksOffANewsstandComic() = runComposeUiTest {
        // Given: a comic whose catalog UPC carries the 2-digit periodical add-on (FIX-101)
        val conan = batman.copy(id = ComicBookId(131), issueNumber = ComicBookIssueNumber("131"))
        val conanCatalog = FakeCatalog(releases = listOf(conan), details = mapOf(conan.id to conan.copy(upc = "07148602498902")))
        val newsstand = PullListViewModel(
            FakePullListRepository(listOf(PullListEntry.ByPublisher("DC Comics"))),
            LookupWeeklyPullListUseCase(conanCatalog) { today },
            Clock { today },
            LookupComicBookInCatalogUseCase(conanCatalog),
        )
        runBlocking { withTimeout(5_000) { newsstand.state.first { it.hasComicBooks } } }
        val camera = FakeScanner(mapOf("Scan February" to ("071486024989" to "02")))
        setContent { PullListScanScreen(newsstand, camera, onClose = {}) }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTextExists("07148602498902") }

        // When
        onNodeWithText("Scan February").performClick()

        // Then: matched on all 14 digits
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTextExists("1 of 1 scanned") }
        onNodeWithText("Checked off!").assertIsDisplayed()
    }

    private fun ComposeUiTest.onAllNodesWithTextExists(text: String): Boolean = onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private class FakePullListRepository(entries: List<PullListEntry>) : PullListRepository {
        private val entries = MutableStateFlow(entries)
        val pickUps = MutableStateFlow(emptySet<ComicBookId>())
        private val skips = MutableStateFlow(emptySet<ComicBookId>())
        var toggles = 0

        override fun observePullList(): Flow<List<PullListEntry>> = entries
        override suspend fun addToPullList(entry: PullListEntry) = entries.update { it + entry }
        override suspend fun removeFromPullList(entry: PullListEntry) = entries.update { it - entry }
        override suspend fun refreshPullList(): Result<Unit> = Result.Success(Unit)
        override suspend fun isComicBookOnPullList(comicBook: ComicBook): Boolean = entries.value.any { it.matches(comicBook) }
        override fun observeThisWeekPickUps(weekStart: CalendarDate): Flow<Set<ComicBookId>> = pickUps
        override suspend fun togglePickedUp(
            weekStart: CalendarDate,
            comicBookId: ComicBookId,
        ) {
            toggles++
            pickUps.update { if (comicBookId in it) it - comicBookId else it + comicBookId }
        }
        override fun observeThisWeekSkips(weekStart: CalendarDate): Flow<Set<ComicBookId>> = skips
        override suspend fun toggleSkipped(
            weekStart: CalendarDate,
            comicBookId: ComicBookId,
        ) = skips.update { if (comicBookId in it) it - comicBookId else it + comicBookId }
    }

    private class FakeCatalog(
        private val releases: List<ComicBook>,
        private val details: Map<ComicBookId, ComicBook>,
    ) : ComicBookCatalogRepository {
        /** Holds by-id lookups in flight while set. */
        var lookupGate: CompletableDeferred<Unit>? = null

        override suspend fun findComicBookById(id: ComicBookId): Result<ComicBook> {
            lookupGate?.await()
            return details[id]?.let { Result.Success(it) } ?: Result.Failure(ApplicationError.NotFound)
        }
        override suspend fun findComicBookCreatorById(id: ComicBookCreatorId): Result<ComicBookCreator> = Result.Failure(ApplicationError.NotFound)
        override suspend fun findStoryArcById(id: StoryArcId): Result<StoryArc> = Result.Failure(ApplicationError.NotFound)
        override suspend fun findComicBookReleasesInRange(
            from: CalendarDate,
            to: CalendarDate,
            publisherNames: Set<String>,
        ): Result<List<ComicBook>> = Result.Success(releases)
    }
}
