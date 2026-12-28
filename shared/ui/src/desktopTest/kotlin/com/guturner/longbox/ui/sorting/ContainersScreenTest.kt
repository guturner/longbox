package com.guturner.longbox.ui.sorting

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.labeling.constants.ContainerLabelLogo
import com.guturner.longbox.domain.labeling.constants.ContainerLabelTextPosition
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.presentation.sorting.views.ContainerViewModel
import com.guturner.longbox.ui.FakeLibrary
import com.guturner.longbox.ui.FakePlatform
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.NOWHERE
import com.guturner.longbox.ui.PlatformServices
import com.guturner.longbox.ui.await
import com.guturner.longbox.ui.awaitText
import com.guturner.longbox.ui.click
import com.guturner.longbox.ui.containerNamed
import com.guturner.longbox.ui.copyOf
import com.guturner.longbox.ui.issue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The shelves with the real view model over an in-memory library. */
@OptIn(ExperimentalTestApi::class)
class ContainersScreenTest {

    private val stack = containerNamed("New Comics", ContainerKind.STACK)
    private val box = containerNamed("Box", ContainerKind.SHORT_BOX, entryCount = 149)
    private val library = FakeLibrary(containers = listOf(stack, box))
    private val opened = mutableListOf<String>()

    /** The logos it was asked to put in a QR code. */
    private val qrLogos = mutableSetOf<Int>()
    private val printer = object : PlatformServices by FakePlatform() {
        override val supportsQrCode = true

        override fun generateQrCode(
            content: String,
            sizePx: Int,
            logoBytes: ByteArray?,
            centerText: String?,
            textAbove: Boolean,
        ): ImageBitmap {
            logoBytes?.let { qrLogos += it.size }
            return ImageBitmap(sizePx, sizePx)
        }
    }

    private fun ComposeUiTest.showShelves(
        platform: PlatformServices = FakePlatform(),
        zoom: ShelfZoom = ShelfZoom.DEFAULT,
        onZoom: (ShelfZoom) -> Unit = {},
    ) {
        val viewModel = ContainerViewModel(library, library.comics)
        setContent {
            CompositionLocalProvider(LocalPlatform provides platform) {
                ContainersScreen(viewModel, onFilterByContainer = { opened += it.name }, NOWHERE, shelfZoom = zoom, onShelfZoomChange = onZoom)
            }
        }
        awaitText("Box")
    }

    private fun ComposeUiTest.options(
        index: Int,
        action: String,
    ) {
        onAllNodesWithContentDescription("Options")[index].performClick()
        click(action)
    }

    @Test
    fun testAContainerIsDraggedToAnotherPlaceOnTheShelf() = runComposeUiTest {
        // Given
        showShelves()
        assertEquals(listOf("New Comics", "Box"), library.shelf())

        // When: the box is picked up and dropped where the stack stands
        val stackAt = onNodeWithText("New Comics").getUnclippedBoundsInRoot()
        val boxAt = onNodeWithText("Box").getUnclippedBoundsInRoot()
        onNodeWithText("Box").performTouchInput {
            down(center)
            advanceEventTime(1_000)
            moveBy(Offset((stackAt.left - boxAt.left).toPx() / 2, 0f))
            moveBy(Offset((stackAt.left - boxAt.left).toPx() / 2, 0f))
            up()
        }

        // Then
        await { library.shelf().filterNotNull() == listOf("Box", "New Comics") }
        assertEquals(emptyList(), opened, "Dragging isn't opening")
    }

    @Test
    fun testAContainerIsRenamedAndTakenAway() = runComposeUiTest {
        // Given
        showShelves()

        // When / Then
        options(1, "Rename")
        awaitText("Rename container")
        onAllNodes(hasSetTextAction() and hasText("Box"))[0].performTextReplacement("Court of Owls")
        onAllNodesWithText("Rename")[0].performClick()
        awaitText("Court of Owls")

        // When / Then
        options(0, "Remove")
        await { library.containers.value.map { it.name } == listOf("Court of Owls") }
    }

    @Test
    fun testAChangeThatFailsSaysWhy() = runComposeUiTest {
        // Given
        showShelves()
        library.failure = ApplicationError.Offline

        // When
        options(0, "Remove")

        // Then
        awaitText("Can't reach the server. Is Tailscale connected?").assertIsDisplayed()
        assertEquals(2, library.containers.value.size)
    }

    @Test
    fun testALabelIsMadeChangedAndCleared() = runComposeUiTest {
        // Given
        showShelves()

        // When: text is kept to what fits
        options(1, "Label")
        awaitText("Select a logo above").assertExists()
        onNodeWithContentDescription("CONAN").performScrollTo().performClick()
        click("Logo + text above")
        onNodeWithText("Text (max 10 chars)").performScrollTo().performTextInput("CIMMERIA")
        onNode(hasSetTextAction() and hasText("CIMMERIA")).performTextInput(" AND MORE")
        onNodeWithText("QR codes are not available on this platform.").assertExists()
        click("Save")

        // Then
        await { library.container("Box").label == ContainerLabel(ContainerLabelLogo.CONAN, "CIMMERIA", ContainerLabelTextPosition.ABOVE) }

        // When
        options(1, "Label")
        click("Clear")

        // Then
        await { library.container("Box").label == null }
    }

    @Test
    fun testEveryLogoCanGoInTheQrCode() = runComposeUiTest {
        // Given
        showShelves(printer)
        options(1, "Label")
        awaitText("Select a logo above")

        // When
        ContainerLabelLogo.entries.forEachIndexed { i, logo ->
            onNodeWithContentDescription(logo.name).performScrollTo().performClick()
            await { qrLogos.size == i + 1 }
        }

        // Then: each its own picture
        onNodeWithContentDescription("QR code for Box").assertExists()
        assertEquals(ContainerLabelLogo.entries.size, qrLogos.size)
    }

    @Test
    fun testTheWheelZoomsOnlyWithControlHeld() = runComposeUiTest {
        // Given
        val zooms = mutableListOf<ShelfZoom>()
        showShelves(onZoom = { zooms += it })

        // When
        onNodeWithText("Box").performMouseInput {
            moveTo(center)
            scroll(-200f)
        }

        // Then
        assertEquals(emptyList(), zooms)

        // When
        onNodeWithText("Box").performKeyInput { keyDown(Key.CtrlLeft) }
        onNodeWithText("Box").performMouseInput { scroll(-200f) }

        // Then
        assertEquals(listOf(ShelfZoom.DEFAULT.zoomedIn), zooms.take(1))
    }

    @Test
    fun testTheArrowKeysPanTheShelves() = runComposeUiTest {
        // Given: zoomed in to two across, with four containers on the shelf (FIX-73)
        runBlocking { listOf("Third", "Fourth").forEach { library.createContainer(it, ContainerKind.SHORT_BOX) } }
        showShelves(zoom = ShelfZoom.DETAILED)
        fun left() = onNodeWithText("New Comics").getUnclippedBoundsInRoot().left
        val start = left()

        // When / Then
        onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        await { left() < start }

        // When / Then
        onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        await { left() == start }
    }

    @Test
    fun testZoomedAllTheWayInEachContainerSaysWhatItIs() = runComposeUiTest {
        // When
        showShelves(zoom = ShelfZoom.entries.first())

        // Then
        listOf("Stack", "Short Box").forEach { awaitText(it).assertExists() }
    }

    @Test
    fun testANearlyFullBoxSaysSoAtEveryZoom() = runComposeUiTest {
        // Given: a short box with room for one more
        library.comics.value = List(149) { copyOf(issue("Batman", it), id = "$it", container = box) }
        var zoom by mutableStateOf(ShelfZoom.entries.first())
        setContent {
            CompositionLocalProvider(LocalPlatform provides FakePlatform()) {
                ContainersScreen(remember { ContainerViewModel(library, library.comics) }, onFilterByContainer = {}, NOWHERE, shelfZoom = zoom)
            }
        }

        // When / Then
        ShelfZoom.entries.forEach {
            zoom = it
            awaitText("149/150", substring = true).assertExists()
        }
    }

    @Test
    fun testALogoWithoutTextLeavesTheTextOut() = runComposeUiTest {
        // Given: text typed, then thought better of
        showShelves()
        options(1, "Label")
        onNodeWithContentDescription("DC").performScrollTo().performClick()
        click("Logo + text below")
        onNodeWithText("Text (max 10 chars)").performScrollTo().performTextInput("OWLS")

        // When
        onNodeWithText("Logo only").performScrollTo().performClick()
        click("Save")

        // Then
        await { library.container("Box").label == ContainerLabel(ContainerLabelLogo.DC) }

        // When: saved with no logo at all
        library.containers.update { all -> all.map { it.copy(label = null) } }
        options(1, "Label")
        awaitText("Select a logo above")
        click("Save")

        // Then
        assertNull(library.container("Box").label)
    }

    @Test
    fun testAMessageGoesAwayByItself() = runComposeUiTest {
        // Given
        showShelves()
        library.failure = ApplicationError.Offline
        options(0, "Remove")
        awaitText("Can't reach the server. Is Tailscale connected?")

        // When
        mainClock.advanceTimeBy(10_000)

        // Then
        await { onAllNodesWithText("Can't reach the server. Is Tailscale connected?").fetchSemanticsNodes().isEmpty() }
    }
}
