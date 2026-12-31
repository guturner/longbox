package com.guturner.longbox.ui.scanning

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.collecting.usecases.AddComicBookToCollectionUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.scanning.usecases.CheckComicBookOwnershipUseCase
import com.guturner.longbox.domain.scanning.usecases.QueueComicBookScanUseCase
import com.guturner.longbox.domain.sorting.usecases.CheckContainerRoomUseCase
import com.guturner.longbox.presentation.scanning.views.ManualCatalogLookupViewModel
import com.guturner.longbox.presentation.scanning.views.ScanViewModel
import com.guturner.longbox.ui.FakeCatalogSearch
import com.guturner.longbox.ui.FakeLibrary
import com.guturner.longbox.ui.await
import com.guturner.longbox.ui.awaitText
import com.guturner.longbox.ui.click
import com.guturner.longbox.ui.components.ISSUE_CANDIDATE_TAG
import com.guturner.longbox.ui.containerNamed
import com.guturner.longbox.ui.issue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Manual Lookup's Title side (FEAT-55), with the real view models: a comic with no barcode, found by what's on its cover. */
@OptIn(ExperimentalTestApi::class)
class ManualLookupDialogTest {

    /** Conan the Barbarian #1, from 1970: no barcode, and no store date. */
    private val conan = issue("Conan the Barbarian", 1, publisher = "Marvel").copy(coverDate = CalendarDate(1970, 10, 1))
    private val conanDarkHorse = issue("Conan", 1, publisher = "Dark Horse Comics")
    private val longBox = containerNamed("Long Box 1")
    private val library = FakeLibrary(containers = listOf(longBox)).apply { catalog = listOf(conan, conanDarkHorse) }
    private val catalogSearch = FakeCatalogSearch(issues = listOf(conan, conanDarkHorse))

    private fun ComposeUiTest.showLookup() {
        val room = CheckContainerRoomUseCase(library, library)
        val scan = ScanViewModel(
            QueueComicBookScanUseCase(library),
            CheckComicBookOwnershipUseCase(library),
            nowMillis = { 0 },
            containerRepository = library,
            checkContainerRoomUseCase = room,
        )
        val lookup = ManualCatalogLookupViewModel(catalogSearch, library, AddComicBookToCollectionUseCase(library), room, longBox.id, searchDebounceMillis = 0)
        setContent { ManualLookupDialog(scan, lookup, onDismiss = {}) }
    }

    /** The field, rather than the toggle that says the same. */
    private fun ComposeUiTest.titleField() = onNode(hasSetTextAction() and hasText("Title"))

    private fun ComposeUiTest.findConan(button: String = "Find") {
        titleField().performTextInput("conan")
        click("Conan the Barbarian (2024)")
        onNodeWithText("Issue #").performTextInput("1")
        click(button)
        await { onAllNodesWithTag(ISSUE_CANDIDATE_TAG).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun testItOpensOnUpcAsBefore() = runComposeUiTest {
        // When
        showLookup()

        // Then
        awaitText("Manual Lookup").assertIsDisplayed()
        onNodeWithText("UPC").assertIsSelected()
        onNodeWithText("UPC (11 or 12 digits)").assertIsDisplayed()
        onNodeWithText("2- or 5-digit Code").assertIsDisplayed()
        titleField().assertDoesNotExist()

        // When / Then
        click("Title")
        titleField().assertIsDisplayed()
        onNodeWithText("Publisher (optional)").assertIsDisplayed()
        onNodeWithText("Issue #").assertIsDisplayed()
        onNodeWithText("UPC (11 or 12 digits)").assertDoesNotExist()
        onNodeWithText("Find").assertIsNotEnabled()
    }

    @Test
    fun testAComicFromBeforeBarcodesIsAddedToTheBox() = runComposeUiTest {
        // Given
        showLookup()
        click("Title")

        // When: the publisher narrows the titles
        onNodeWithText("Publisher (optional)").performTextInput("mar")
        click("Marvel")
        titleField().performTextInput("conan")
        awaitText("Conan the Barbarian (2024)")
        onNodeWithText("Conan (2024)").assertDoesNotExist()
        click("Conan the Barbarian (2024)")
        onNodeWithText("Issue #").performTextInput("1")
        onNodeWithText("Find").assertIsEnabled().performClick()

        // Then: picked by its cover
        awaitText("Cover date Oct 1970").assertExists()
        onNodeWithTag(ISSUE_CANDIDATE_TAG).performClick()
        awaitText("Added Conan the Barbarian (2024) #1").assertExists()
        val added = library.comics.value.single()
        assertNull(added.scannedBarcode)
        assertEquals("Long Box 1", added.containerName)
    }

    @Test
    fun testAddingItAgainAsksFirst() = runComposeUiTest {
        // Given
        showLookup()
        click("Title")
        findConan()
        onNodeWithTag(ISSUE_CANDIDATE_TAG).performClick()
        awaitText("Added Conan the Barbarian (2024) #1")

        // When: the title is still there, so only the number is typed
        onNodeWithText("Issue #").performTextInput("1")
        click("Find")
        await { onAllNodesWithTag(ISSUE_CANDIDATE_TAG).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(ISSUE_CANDIDATE_TAG).performClick()

        // Then
        awaitText("You have 1 copy of \"Conan the Barbarian (2024) #1\". Add another copy?")
        click("Add copy")
        await { library.comics.value.single().copyCount == 2 }
    }

    @Test
    fun testCheckingInAShopThenBuying() = runComposeUiTest {
        // Given
        showLookup()
        click("Title")
        click("Already In Collection?")
        findConan(button = "Check")

        // When / Then
        onNodeWithTag(ISSUE_CANDIDATE_TAG).performClick()
        awaitText("Not in your library").assertExists()
        click("I bought it: add to collection")
        awaitText("Added to your library").assertExists()
        assertEquals(1, library.comics.value.size)
    }

    @Test
    fun testCheckingForAComicAlreadyOwned() = runComposeUiTest {
        // Given: one added before
        showLookup()
        click("Title")
        findConan()
        onNodeWithTag(ISSUE_CANDIDATE_TAG).performClick()
        awaitText("Added Conan the Barbarian (2024) #1")

        // When: checked for by its number, the title being there still
        click("Already In Collection?")
        onNodeWithText("Issue #").performTextInput("1")
        click("Check")
        awaitText("Tap the issue to check for it.")
        onNodeWithTag(ISSUE_CANDIDATE_TAG).performClick()

        // Then: said so, and nothing added
        awaitText("You own this").assertExists()
        onNodeWithText("I bought it: add to collection").assertDoesNotExist()
        assertEquals(1, library.comics.value.single().copyCount)
    }

    @Test
    fun testTheButtonSaysTheSameWhenCheckingByUpcOrByTitle() = runComposeUiTest {
        // Given
        showLookup()

        // When / Then: checking
        click("Already In Collection?")
        onNodeWithText("Check").assertIsDisplayed()
        val byUpc = onNodeWithText("Check").getUnclippedBoundsInRoot()
        click("Title")
        onNodeWithText("Check").assertIsDisplayed()
        onNodeWithText("Find").assertDoesNotExist()
        val byTitle = onNodeWithText("Check").getUnclippedBoundsInRoot()
        assertEquals(byUpc.left, byTitle.left)
        assertEquals(byUpc.right, byTitle.right)

        // When / Then: adding
        click("Add to Collection")
        onNodeWithText("Find").assertIsDisplayed()
        onNodeWithText("Check").assertDoesNotExist()
    }

    @Test
    fun testWhatCantBeFoundSaysSo() = runComposeUiTest {
        // Given
        showLookup()
        click("Title")

        // When / Then
        onNodeWithText("Publisher (optional)").performTextInput("zzz")
        awaitText("No publishers match.").assertExists()
        titleField().performTextInput("zzz")
        awaitText("No titles match.").assertExists()

        // When / Then
        catalogSearch.failure = ApplicationError.Offline
        titleField().performTextInput("z")
        awaitText("Can't reach the server. Is Tailscale connected?").assertExists()
    }
}
