package com.guturner.longbox.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.marketplace.repositories.PreferredSellerRepository
import com.guturner.longbox.presentation.marketplace.views.PreferredSellersViewModel
import com.guturner.longbox.ui.ThemeMode
import com.guturner.longbox.ui.components.CoverSize
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class AppSettingsDialogTest {

    private val repository = object : PreferredSellerRepository {
        var stored = listOf("tfaw", "mycomicshop")
        override suspend fun preferredSellers(): Result<List<String>> = Result.Success(stored)
        override suspend fun save(sellers: List<String>): Result<List<String>> {
            stored = sellers
            return Result.Success(sellers)
        }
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
}
