package com.guturner.longbox.ui.collecting

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.centerX
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.PlatformContext
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.sorting.constants.ComicBookDividerColor
import com.guturner.longbox.domain.sorting.entities.BoxItem
import com.guturner.longbox.domain.sorting.entities.ComicBookDivider
import com.guturner.longbox.ui.FakePlatform
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.PlatformServices
import com.guturner.longbox.ui.components.LocalCoverImageLoader
import com.guturner.longbox.ui.copyOf
import com.guturner.longbox.ui.issue
import kotlinx.coroutines.test.advanceTimeBy
import kotlin.test.Test
import kotlin.test.assertEquals

/** Flipping through a box: what a tap, a long press and a drag do to a comic, a scan and a divider. */
@OptIn(ExperimentalTestApi::class)
class BoxBrowseContentTest {

    private val divider = ComicBookDivider(ComicBookDividerId("d"), "Owls", ComicBookDividerColor.PINK, 0)
    private val batman = copyOf(issue("Batman", 1, imageUrl = "https://static.metron.cloud/batman.jpg"), id = "batman").copy(isLinkedByHand = true)
    private val saved = copyOf(null, id = "saved").copy(isQueuedOnDevice = true)
    private val unmatched = copyOf(null, id = "unmatched", state = ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED)

    /** Everything the box was told to do, in order. */
    private val done = mutableListOf<String>()

    /** Covers asked for, by the address they'd be fetched from. */
    private val covers = mutableSetOf<String>()

    private val web = object : PlatformServices by FakePlatform() {
        // The web app fetches covers through its own server.
        override fun imageUrl(original: String): String = original.replace("https://static.metron.cloud", "/images").also { covers += it }
    }

    private fun ComposeUiTest.showBox(
        vararg items: BoxItem,
        isSelecting: Boolean = false,
        selected: List<ComicBookCollectionEntryId> = emptyList(),
    ) = setContent {
        CompositionLocalProvider(LocalPlatform provides web, LocalCoverImageLoader provides ImageLoader(PlatformContext.INSTANCE)) {
            Box(Modifier.size(400.dp, 700.dp)) {
                BoxBrowseContent(
                    items = items.toList(),
                    onOpenComic = { done += "open" },
                    onRemove = { done += "remove ${it.value}" },
                    onOpenDiagnostics = { done += "look at ${it.id.value}" },
                    isSelectionMode = isSelecting,
                    selectedComicBookCollectionEntryIds = selected,
                    onEnterSelection = { done += "select ${it.value}" },
                    onToggleSelection = { done += "toggle ${it.value}" },
                    onEditDivider = { done += "edit ${it.title}" },
                    onMoveDivider = { moved, position -> done += "move ${moved.title} to $position" },
                )
            }
        }
    }

    private fun ComposeUiTest.press(isLong: Boolean = false) = onRoot().performTouchInput {
        val page = Offset(centerX, height * 0.3f)
        if (isLong) longClick(page) else click(page)
    }

    /** The strip of cover tops along the bottom of the box. */
    private fun ComposeUiTest.onStrip(gesture: TouchInjectionScope.(center: Offset) -> Unit) =
        onRoot().performTouchInput { gesture(Offset(200.dp.toPx(), 670.dp.toPx())) }

    @Test
    fun testAComicOpensAndALongPressPicksIt() = runComposeUiTest {
        // Given
        showBox(BoxItem.Comic(batman))
        onNodeWithContentDescription("Linked by hand", substring = true).assertExists()

        // When
        press()
        press(isLong = true)

        // Then: its cover came by way of the platform
        assertEquals(listOf("open", "select batman"), done)
        assertEquals(setOf("/images/batman.jpg"), covers)
    }

    @Test
    fun testWhileSelectingEveryPressPicksOrUnpicks() = runComposeUiTest {
        // Given
        showBox(BoxItem.Comic(batman), isSelecting = true, selected = listOf(batman.id))
        onNodeWithText("1").assertExists()

        // When
        press()
        press(isLong = true)

        // Then
        assertEquals(listOf("toggle batman", "toggle batman"), done)
    }

    @Test
    fun testAScanMetronDoesntKnowCanBeLookedAtOrRemoved() = runComposeUiTest {
        // Given
        showBox(BoxItem.Comic(unmatched))

        // When
        press()
        onNodeWithText("Remove").performClick()

        // Then
        assertEquals(listOf("look at unmatched", "remove unmatched"), done)
    }

    @Test
    fun testAScanStillOnTheDeviceHasNothingToLookAtYet() = runComposeUiTest {
        // Given
        showBox(BoxItem.Comic(saved))
        onNodeWithText(saved.scannedBarcode.orEmpty(), substring = true).assertExists()

        // When
        press()

        // Then
        assertEquals(emptyList(), done)
    }

    @Test
    fun testADividerIsEditedOrPickedUpAndDropped() = runComposeUiTest {
        // Given
        showBox(BoxItem.Divider(divider), BoxItem.Comic(batman))

        // When
        press()
        press(isLong = true)
        onNodeWithText("Drop it in front of this one").assertExists()
        onNodeWithText("Drop here").performClick()

        // Then
        assertEquals(listOf("edit Owls", "move Owls to 0"), done)
    }

    @Test
    fun testWhileSelectingADividerStaysPut() = runComposeUiTest {
        // Given
        showBox(BoxItem.Divider(divider), BoxItem.Comic(batman), isSelecting = true)

        // When
        press()
        press(isLong = true)

        // Then
        assertEquals(emptyList(), done)
        onNodeWithText("Drop here").assertDoesNotExist()
    }

    @Test
    fun testTheStripIsDraggedToFlipThroughTheBox() = runComposeUiTest {
        // Given
        showBox(*(1..20).map { BoxItem.Comic(copyOf(issue("Batman", it), id = "$it")) }.toTypedArray())
        onNodeWithText("1 of 20").assertExists()

        // When: dragged left, past where a press would count as a long one
        onStrip { center ->
            down(center)
            repeat(10) { moveBy(Offset(-60.dp.toPx(), 0f)) }
            up()
        }
        waitForIdle()

        // Then
        onNodeWithText("1 of 20").assertDoesNotExist()
        onNodeWithText("of 20", substring = true).assertExists()
    }

    @Test
    fun testADividerIsPickedUpFromTheStripAndDroppedWhereItIsLetGo() = runComposeUiTest {
        // Given
        showBox(BoxItem.Divider(divider), BoxItem.Comic(batman), BoxItem.Comic(copyOf(issue("Batman", 2), id = "two")))
        waitForIdle()

        // When: its top is held in the middle of the strip, where the strip stays still, and let go
        mainClock.autoAdvance = false // while it's held the strip never comes to rest
        onStrip { center -> down(center) }
        mainClock.advanceTimeBy(1_000)
        onNodeWithText("Drop here").assertExists()
        onStrip { up() }
        mainClock.autoAdvance = true
        waitForIdle()

        // Then
        assertEquals(listOf("move Owls to 0"), done)
    }
}
