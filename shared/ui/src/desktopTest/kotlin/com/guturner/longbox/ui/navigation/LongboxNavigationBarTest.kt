package com.guturner.longbox.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.PlatformServices
import com.guturner.longbox.ui.ScannerContent
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** FEAT-53: the one bar every page has. */
@OptIn(ExperimentalTestApi::class)
class LongboxNavigationBarTest {

    /** Everything the bar led to, in order. */
    private val opened = mutableListOf<String>()

    private val navigation = NavigationActions(
        onBack = { opened += "back" },
        onGoHome = { opened += "home" },
        onOpenSettings = { opened += "settings" },
        onOpenMenuItem = { opened += it.label },
    )

    private fun platform(isCompactLayout: Boolean) = object : PlatformServices {
        override suspend fun openSignIn(pageFor: suspend (returnTo: String) -> String?): String? = null

        override val scanner: ScannerContent? = null

        override val isCompactLayout: Boolean = isCompactLayout
    }

    /** The bar of a page with a refresh button and something in the middle. */
    private fun ComposeUiTest.showBar(
        width: Dp = DESKTOP,
        isCompactLayout: Boolean = false,
        navigation: NavigationActions = this@LongboxNavigationBarTest.navigation,
        title: String = "Pull List",
        subtitle: String? = null,
        pageMenuItems: List<PageMenuItem> = emptyList(),
    ) = setContent {
        CompositionLocalProvider(LocalPlatform provides platform(isCompactLayout)) {
            Box(Modifier.requiredWidth(width).testTag("bar")) {
                LongboxNavigationBar(
                    title = title,
                    subtitle = subtitle,
                    navigation = navigation,
                    pageMenuItems = pageMenuItems,
                    center = { Text("middle") },
                    actions = { RefreshButton({ opened += "refresh" }) },
                )
            }
        }
    }

    private fun ComposeUiTest.described(description: String) = onNodeWithContentDescription(description)

    private val SemanticsNodeInteraction.bounds get() = getUnclippedBoundsInRoot()

    private fun ComposeUiTest.assertLeftToRight(vararg parts: SemanticsNodeInteraction) {
        val bounds = parts.map { it.bounds }
        bounds.zipWithNext().forEach { (left, right) -> assertTrue(left.right <= right.left, "$left should be left of $right") }
    }

    @Test
    fun testOnAComputerEverythingIsInOneRowInOrder() = runComposeUiTest {
        // Given
        showBar()

        // Then
        assertLeftToRight(
            described("Home"),
            described("Back"),
            onNodeWithText("Pull List"),
            onNodeWithText("middle"),
            described("Refresh"),
            described("Settings"),
            described("Menu"),
        )
    }

    @Test
    fun testTheMiddleIsTheMiddleOfTheBar() = runComposeUiTest {
        // Given
        showBar()

        // Then: of the whole bar, though the two sides differ in width
        val middle = onNodeWithText("middle").bounds
        val center = (middle.left + middle.right) / 2
        assertTrue(abs((center - DESKTOP / 2).value) <= 1f, "$center should be the middle of $DESKTOP")
    }

    @Test
    fun testALongTitleMovesTheMiddleOverRatherThanUnderIt() = runComposeUiTest {
        // Given
        showBar(title = "The Amazing Spider-Man: Renew Your Vows, the complete collection")

        // Then
        assertLeftToRight(onNodeWithText("The Amazing", substring = true), onNodeWithText("middle"), described("Refresh"))
    }

    @Test
    fun testTheBarAndLogoAreBiggerOnAComputerThanOnAPhone() = runComposeUiTest {
        // Given
        showBar()

        // Then: the bar, over the 6dp rainbow
        assertEquals(80.dp + RAINBOW, onNodeWithTag("bar").bounds.height)
        assertEquals(NavigationLogoSize + LOGO_PADDING, described("Home").bounds.width)
    }

    @Test
    fun testAnAndroidTabletKeepsTheHeightInOneRow() = runComposeUiTest {
        // Given
        showBar(isCompactLayout = true)

        // Then
        assertEquals(64.dp + RAINBOW, onNodeWithTag("bar").bounds.height)
        assertEquals(CompactNavigationLogoSize + LOGO_PADDING, described("Home").bounds.width)
        assertLeftToRight(onNodeWithText("middle"), described("Refresh"), described("Settings"))
    }

    @Test
    fun testOnAPhoneOnlyTheMiddleIsInASecondRow() = runComposeUiTest {
        // Given
        showBar(width = PHONE, isCompactLayout = true)

        // Then: every icon in the first row, in order
        assertLeftToRight(
            described("Home"),
            described("Back"),
            onNodeWithText("Pull List"),
            described("Refresh"),
            described("Settings"),
            described("Menu"),
        )
        assertEquals(described("Menu").bounds.top, described("Refresh").bounds.top)
        assertTrue(described("Menu").bounds.bottom <= onNodeWithText("middle").bounds.top)
        assertEquals(64.dp + 48.dp + RAINBOW, onNodeWithTag("bar").bounds.height)
    }

    @Test
    fun testOnAPhoneALongTitleIsCutShortRatherThanPushingTheIconsOff() = runComposeUiTest {
        // Given
        showBar(width = PHONE, title = "The Amazing Spider-Man: Renew Your Vows, the complete collection")

        // Then
        assertLeftToRight(described("Back"), onNodeWithText("The Amazing", substring = true), described("Refresh"), described("Menu"))
        assertTrue(described("Menu").bounds.right <= PHONE)
    }

    @Test
    fun testAPhonePageWithNothingInTheMiddleHasNoSecondRow() = runComposeUiTest {
        // Given
        setContent {
            CompositionLocalProvider(LocalPlatform provides platform(isCompactLayout = true)) {
                Box(Modifier.requiredWidth(PHONE).testTag("bar")) { LongboxNavigationBar("Batman #1", navigation, actions = { RefreshButton({}) }) }
            }
        }

        // Then
        assertEquals(64.dp + RAINBOW, onNodeWithTag("bar").bounds.height)
    }

    @Test
    fun testTheSubtitleFollowsTheTitleOnAComputerAndSitsUnderItOnAPhone() {
        runComposeUiTest {
            // Given
            showBar(subtitle = "Dec 23")

            // Then
            onNodeWithText("Pull List · Dec 23").assertExists()
        }
        runComposeUiTest {
            // Given
            showBar(width = PHONE, subtitle = "Dec 23")

            // Then
            assertTrue(onNodeWithText("Pull List").bounds.bottom <= onNodeWithText("Dec 23").bounds.top)
        }
    }

    @Test
    fun testTheShelvesHaveNoBackButton() = runComposeUiTest {
        // Given
        showBar(navigation = navigation.copy(onBack = null))

        // Then
        described("Back").assertDoesNotExist()
        assertLeftToRight(described("Home"), onNodeWithText("Pull List"))
    }

    @Test
    fun testTheButtonsDoTheirJobs() = runComposeUiTest {
        // Given
        showBar()

        // When
        listOf("Home", "Back", "Refresh", "Settings").forEach { described(it).performClick() }

        // Then
        assertEquals(listOf("home", "back", "refresh", "settings"), opened)
    }

    @Test
    fun testTheMenuIsInItsOrderWithoutHelpOrQuit() = runComposeUiTest {
        // Given
        showBar(title = "Longbox")

        // When
        described("Menu").performClick()

        // Then
        val tops = MENU.map { onNodeWithText(it).bounds.top }
        assertEquals(tops.sorted(), tops)
        onNodeWithText("Help").assertDoesNotExist()
        listOf("Quit", "API Monitor", "Logs").forEach { onNodeWithText(it).assertDoesNotExist() }
    }

    @Test
    fun testTheSeparatorSitsAfterStoryArcs() = runComposeUiTest {
        // Given
        showBar(title = "Longbox")
        described("Menu").performClick()

        // Then: a wider gap there than between two items of a group
        val step = onNodeWithText("Story Arcs").bounds.top - onNodeWithText("Pull List").bounds.top
        val overSeparator = onNodeWithText("Tasks").bounds.top - onNodeWithText("Story Arcs").bounds.top
        assertTrue(overSeparator > step, "no separator after Story Arcs")
    }

    @Test
    fun testEachItemClosesTheMenuAndDoesItsJob() = runComposeUiTest {
        // Given
        showBar(title = "Longbox")

        // When
        MENU.forEach { item ->
            described("Menu").performClick()
            onNodeWithText(item).performClick()
            onNodeWithText(item).assertDoesNotExist()
        }

        // Then
        assertEquals(MENU, opened)
    }

    @Test
    fun testAPagesOwnItemComesAfterTheSharedOnes() = runComposeUiTest {
        // Given
        showBar(pageMenuItems = listOf(PageMenuItem("Remove all unresolved") { opened += "removed" }))
        described("Menu").performClick()

        // When
        assertTrue(onNodeWithText("Remove all unresolved").bounds.top >= onNodeWithText("Sign Out").bounds.bottom)
        onNodeWithText("Remove all unresolved").performClick()

        // Then
        assertEquals(listOf("removed"), opened)
        onNodeWithText("Sign Out").assertDoesNotExist()
    }

    @Test
    fun testRefreshIsASpinnerWhileRefreshing() = runComposeUiTest {
        // Given
        setContent { RefreshButton({ opened += "refresh" }, isRefreshing = true) }

        // Then
        described("Refresh").assertDoesNotExist()
    }

    private companion object {
        val DESKTOP = 1000.dp
        val PHONE = 360.dp
        val RAINBOW = 6.dp
        val LOGO_PADDING = 8.dp
        val MENU = listOf("Show All Comics", "New Releases", "Pull List", "Story Arcs", "Tasks", "Sign Out")
    }
}
