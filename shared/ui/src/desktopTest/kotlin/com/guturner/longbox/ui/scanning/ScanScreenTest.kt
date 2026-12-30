package com.guturner.longbox.ui.scanning

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.collecting.usecases.AddComicBookToCollectionUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.scanning.constants.ComicBookBarcodeFormat
import com.guturner.longbox.domain.scanning.usecases.CheckComicBookOwnershipUseCase
import com.guturner.longbox.domain.scanning.usecases.QueueComicBookScanUseCase
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.usecases.CheckContainerRoomUseCase
import com.guturner.longbox.presentation.scanning.constants.ScanMode
import com.guturner.longbox.presentation.scanning.views.ManualCatalogLookupViewModel
import com.guturner.longbox.presentation.scanning.views.ScanViewModel
import com.guturner.longbox.ui.FakeCatalogSearch
import com.guturner.longbox.ui.FakeLibrary
import com.guturner.longbox.ui.ScannerContent
import com.guturner.longbox.ui.await
import com.guturner.longbox.ui.awaitText
import com.guturner.longbox.ui.click
import com.guturner.longbox.ui.containerNamed
import com.guturner.longbox.ui.copyOf
import com.guturner.longbox.ui.issue
import com.guturner.longbox.ui.scanning.ManualLookupDialog
import com.guturner.longbox.ui.scanning.ScanScreen
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The camera scanner and typed lookup with the real view model; the camera reads whatever its buttons say. */
@OptIn(ExperimentalTestApi::class)
class ScanScreenTest {

    private val stack = containerNamed("New Comics", ContainerKind.STACK)
    private val longBox = containerNamed("Long Box 1", ContainerKind.LONG_BOX)
    private val batman = copyOf(issue("Batman", 1), id = "batman", barcode = BATMAN_BARCODE)
    private val library = FakeLibrary(listOf(batman), listOf(stack, longBox))
    private var now = 0L
    private var closes = 0

    private fun viewModel(mode: ScanMode = ScanMode.ADD) = ScanViewModel(
        QueueComicBookScanUseCase(library),
        CheckComicBookOwnershipUseCase(library),
        nowMillis = { now },
        initialMode = mode,
        containerRepository = library,
        checkContainerRoomUseCase = CheckContainerRoomUseCase(library, library),
    )

    /** The other side of the typed lookup, by title; ManualLookupDialogTest covers it. */
    private fun catalogLookup() = ManualCatalogLookupViewModel(
        FakeCatalogSearch(),
        library,
        AddComicBookToCollectionUseCase(library),
        CheckContainerRoomUseCase(library, library),
    )

    private val camera = object : ScannerContent {
        @Composable
        override fun Content(
            format: ComicBookBarcodeFormat,
            onDetected: (mainCode: String, addOn: String?) -> Boolean,
            onClose: () -> Unit,
        ) = Column {
            Button(onClick = { onDetected(BATMAN_BARCODE.take(12), BATMAN_BARCODE.drop(12)) }) { Text("Read Batman") }
            Button(onClick = { onDetected("761941385495", "00211") }) { Text("Read Superman") }
        }
    }

    private fun ComposeUiTest.showCamera(viewModel: ScanViewModel) = setContent { ScanScreen(viewModel, camera, onClose = { closes++ }) }

    private fun superman() = library.comics.value.filter { it.scannedBarcode == "76194138549500211" }

    @Test
    fun testComicsAreScannedIntoTheChosenBox() = runComposeUiTest {
        // Given: new comics go on the oldest stack unless told otherwise
        showCamera(viewModel())
        awaitText("New Comics").performClick()

        // When
        click("Long box · Long Box 1")
        click("Read Superman")

        // Then
        awaitText("1 added this session").assertIsDisplayed()
        awaitText("Added 761941385495 00211 — looking it up…").assertIsDisplayed()
        assertEquals("Long Box 1", superman().single().containerName)

        // When
        click("Done")

        // Then
        assertEquals(1, closes)
    }

    @Test
    fun testAComicAlreadyInTheLibraryIsMovedAddedAgainOrSkipped() = runComposeUiTest {
        // Given
        showCamera(viewModel())
        awaitText("New Comics")

        // When / Then: skipped
        click("Read Batman")
        awaitText("You have 1 copy of \"Batman (2024) #1\" not yet in New Comics. Move it here?", substring = false)
        click("Skip")
        assertNull(library.containerOf(batman.id))

        // When / Then: moved
        now += 60_000
        click("Read Batman")
        click("Move here")
        await { library.containerOf(batman.id) == "New Comics" }

        // When / Then: it's here already, so the only question left is another copy
        now += 60_000
        click("Read Batman")
        awaitText("Add another copy?", substring = true)
        onNodeWithText("Move here").assertDoesNotExist()
        click("Add copy")
        await { library.comics.value.single().copyCount == 2 }
    }

    @Test
    fun testCheckingAtTheShopThenBuying() = runComposeUiTest {
        // Given
        showCamera(viewModel())

        // When
        click("Already In Collection?")
        awaitText("Point at a barcode to check your collection. Works offline.")
        click("Read Batman")

        // Then
        awaitText("You own this").assertIsDisplayed()

        // When: one that isn't owned is bought
        click("Read Superman")
        awaitText("Not in your library")
        click("I bought it: add to collection")

        // Then
        awaitText("Added to your library").assertIsDisplayed()
        assertEquals("New Comics", superman().single().containerName)
    }

    @Test
    fun testABarcodeIsTypedWhereThereIsNoCamera() = runComposeUiTest {
        // Given
        val viewModel = viewModel()
        setContent { ManualLookupDialog(viewModel, catalogLookup(), onDismiss = { closes++ }) }
        val (code, addOn) = "UPC (11 or 12 digits)" to "2- or 5-digit Code"

        // When: digits only are kept
        onNodeWithText(code).performTextInput("7-61941-38549-5")
        onNodeWithText(addOn).performTextInput("00211")
        click("Add")

        // Then
        awaitText("Added 761941385495 00211 — looking it up…").assertIsDisplayed()

        // When: checked rather than added, a little later
        now += 60_000
        click("Already In Collection?")
        click("Check")

        // Then
        awaitText("You own this").assertIsDisplayed()
        click("Close")
        assertEquals(1, closes)
    }

    @Test
    fun testTheTypedLookupsFieldsAndButtonsLineUp() = runComposeUiTest {
        // Given
        val viewModel = viewModel()

        // When
        setContent { ManualLookupDialog(viewModel, catalogLookup(), onDismiss = {}) }

        // Then: both fields are as long as each other, and Add ends where they do
        val upc = onNodeWithText("UPC (11 or 12 digits)").getUnclippedBoundsInRoot()
        val addOn = onNodeWithText("2- or 5-digit Code").getUnclippedBoundsInRoot()
        val add = onNodeWithText("Add").getUnclippedBoundsInRoot()
        assertEquals(upc.left.value, addOn.left.value, absoluteTolerance = 1f)
        assertEquals(upc.right.value, addOn.right.value, absoluteTolerance = 1f)
        assertEquals(upc.right.value, add.right.value, absoluteTolerance = 1f)
        assertTrue(add.top >= addOn.bottom)
    }

    @Test
    fun testTypingABarcodeOfAComicInTheLibraryAsksFirst() = runComposeUiTest {
        // Given
        library.containers.value = emptyList()
        val viewModel = viewModel()
        setContent { ManualLookupDialog(viewModel, catalogLookup(), onDismiss = {}) }

        // When
        onNodeWithText("UPC (11 or 12 digits)").performTextInput(BATMAN_BARCODE)
        click("Add")

        // Then
        awaitText("Already in your library").assertIsDisplayed()
        click("Skip")
        assertEquals(1, library.comics.value.size)
    }

    @Test
    fun testAScanThatCantBeSavedSaysWhy() = runComposeUiTest {
        // Given
        library.failure = ApplicationError.Offline
        showCamera(viewModel())
        awaitText("New Comics")

        // When
        click("Read Superman")

        // Then
        awaitText("Can't reach the server. Is Tailscale connected?").assertIsDisplayed()
        awaitText("0 added this session").assertIsDisplayed()
    }

    @Test
    fun testSeveralCopiesAreCountedWhereverTheyAre() = runComposeUiTest {
        // Given
        library.comics.value = listOf(batman.copy(copyCount = 2))
        val viewModel = viewModel()
        showCamera(viewModel)
        awaitText("New Comics")

        // When / Then
        click("Read Batman")
        awaitText("You have 2 copies", substring = true)
        click("Skip")

        // When / Then: scanning into nothing in particular
        viewModel.selectContainer(null)
        awaitText("No container").assertIsDisplayed()
        now += 60_000
        click("Read Batman")
        awaitText("You have 2 copies of \"Batman (2024) #1\". Add another copy?").assertExists()
    }

    private companion object {
        const val BATMAN_BARCODE = "75960609558200111"
    }
}
