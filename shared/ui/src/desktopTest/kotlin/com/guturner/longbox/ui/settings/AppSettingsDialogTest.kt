package com.guturner.longbox.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.marketplace.repositories.PreferredSellerRepository
import com.guturner.longbox.presentation.marketplace.views.PreferredSellersViewModel
import com.guturner.longbox.ui.ThemeMode
import com.guturner.longbox.ui.await
import com.guturner.longbox.ui.awaitText
import com.guturner.longbox.ui.click
import com.guturner.longbox.ui.components.CoverSize
import com.guturner.longbox.ui.settings.AppSettingsDialog
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class AppSettingsDialogTest {

    private val repository = object : PreferredSellerRepository {
        var stored = listOf("tfaw", "mycomicshop")
        var failure: ApplicationError? = null
        override suspend fun preferredSellers(): Result<List<String>> = failure?.let { Result.Failure(it) } ?: Result.Success(stored)
        override suspend fun save(sellers: List<String>): Result<List<String>> {
            stored = sellers
            return Result.Success(sellers)
        }
    }

    private fun ComposeUiTest.dragSeller(
        name: String,
        rows: Float,
    ) = onNodeWithContentDescription("Drag to reorder $name").performTouchInput {
        // In steps, as a finger moves; a row and its gap are 52dp or so.
        down(center)
        repeat(10) { moveBy(Offset(0f, rows * 60.dp.toPx() / 10)) }
        up()
    }

    private fun dialog(sellers: PreferredSellersViewModel? = PreferredSellersViewModel(repository)) = @Composable {
        AppSettingsDialog(
            coverSize = CoverSize.MEDIUM,
            themeMode = ThemeMode.SYSTEM,
            onCoverSizeChange = {},
            onThemeModeChange = {},
            onDismiss = {},
            preferredSellers = sellers,
        )
    }

    @Test
    fun testSectionsStartClosedAndOpenOneAtATime() = runComposeUiTest {
        // Given
        setContent(dialog())

        // Then: three headings, nothing open
        onNodeWithText("Cover Size").assertIsDisplayed()
        onNodeWithText("Marketplace").assertIsDisplayed()
        onNodeWithText("Theme").assertIsDisplayed()
        onNodeWithText(CoverSize.LARGE.label).assertDoesNotExist()

        // When
        onNodeWithText("Cover Size").performClick()
        waitForIdle()
        onNodeWithText(CoverSize.LARGE.label).assertIsDisplayed()
        onNodeWithText("Marketplace").performClick()
        waitForIdle()

        // Then: Marketplace open, Cover Size closed
        onNodeWithText("1. tfaw").assertIsDisplayed()
        onNodeWithText("2. mycomicshop").assertIsDisplayed()
        onNodeWithText(CoverSize.LARGE.label).assertDoesNotExist()
    }

    @Test
    fun testRemovingASellerSavesTheList() = runComposeUiTest {
        // Given
        setContent(dialog())
        onNodeWithText("Marketplace").performClick()
        waitForIdle()

        // When
        onNodeWithContentDescription("Remove tfaw").performClick()
        waitForIdle()

        // Then
        assertEquals(listOf("mycomicshop"), repository.stored)
        onNodeWithText("1. mycomicshop").assertIsDisplayed()
    }

    @Test
    fun testNoMarketplaceSectionWithoutPreferredSellers() = runComposeUiTest {
        // Given / When
        setContent(dialog(sellers = null))

        // Then
        onNodeWithText("Marketplace").assertDoesNotExist()
    }

    @Test
    fun testSellersAreDraggedIntoOrder() = runComposeUiTest {
        // Given
        setContent(dialog())
        onNodeWithText("Marketplace").performClick()
        waitForIdle()

        // When / Then: down past the next, then back up
        dragSeller("tfaw", rows = 1f)
        await { repository.stored == listOf("mycomicshop", "tfaw") }
        dragSeller("tfaw", rows = -1f)
        await { repository.stored == listOf("tfaw", "mycomicshop") }

        // When / Then: past the end is still the end
        dragSeller("mycomicshop", rows = 1f)
        assertEquals(listOf("tfaw", "mycomicshop"), repository.stored)
    }

    @Test
    fun testSellersThatCantBeLoadedAreTriedAgain() = runComposeUiTest {
        // Given
        repository.failure = ApplicationError.Offline
        setContent(dialog())
        onNodeWithText("Marketplace").performClick()
        awaitText("Can't reach the server. Is Tailscale connected?")

        // When
        repository.failure = null
        click("Retry")

        // Then
        awaitText("1. tfaw").assertExists()
    }

    @Test
    fun testASellerNameThatIsntOneIsExplainedAndASectionClosesAgain() = runComposeUiTest {
        // Given
        setContent(dialog())
        onNodeWithText("Marketplace").performClick()
        awaitText("1. tfaw")

        // When
        onNode(hasSetTextAction()).performTextInput("not a seller!")
        click("Add")

        // Then
        await { onAllNodesWithText("1. tfaw").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(listOf("tfaw", "mycomicshop"), repository.stored)

        // When
        onNodeWithText("Marketplace").performClick()

        // Then
        onNodeWithText("1. tfaw").assertDoesNotExist()
    }
}
