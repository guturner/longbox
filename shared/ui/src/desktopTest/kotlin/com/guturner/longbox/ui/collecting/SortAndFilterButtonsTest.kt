package com.guturner.longbox.ui.collecting

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** FEAT-53: Sort and Filter, side by side on a computer and one button on a phone. */
@OptIn(ExperimentalTestApi::class)
class SortAndFilterButtonsTest {

    private val calls = mutableListOf<String>()
    private val current = mutableStateOf(SortOrFilter.SORT)

    private fun ComposeUiTest.show(
        isStacked: Boolean,
        hasActiveFilters: Boolean = false,
    ) = setContent {
        SortAndFilterButtons(isStacked, current, hasActiveFilters, onSort = { calls += "sort" }, onFilter = { calls += "filter" }) {}
    }

    @Test
    fun testOnAComputerBothShow() = runComposeUiTest {
        // Given
        show(isStacked = false, hasActiveFilters = true)

        // When
        onNodeWithContentDescription("Sort").performClick()
        onNodeWithContentDescription("Filter").performClick()

        // Then
        assertEquals(listOf("sort", "filter"), calls)
        onNodeWithContentDescription("Choose Sort or Filter").assertDoesNotExist()
    }

    @Test
    fun testOnAPhoneTheOneButtonSortsToStartWith() = runComposeUiTest {
        // Given
        show(isStacked = true)

        // When
        onNodeWithContentDescription("Sort").performClick()

        // Then
        assertEquals(listOf("sort"), calls)
        onNodeWithContentDescription("Filter").assertDoesNotExist()
    }

    @Test
    fun testALongPressSwitchesTheButtonAndDoesWhatWasPicked() = runComposeUiTest {
        // Given
        show(isStacked = true, hasActiveFilters = true)

        // When
        onNodeWithContentDescription("Sort").performTouchInput { longClick() }
        onNodeWithText("Filter").performClick()

        // Then: filtering, and it's what the next tap does
        assertEquals(listOf("filter"), calls)
        onNodeWithContentDescription("Filter").assertIsDisplayed().performClick()
        assertEquals(listOf("filter", "filter"), calls)
    }

    @Test
    fun testTheArrowSwitchesItBack() = runComposeUiTest {
        // Given
        current.value = SortOrFilter.FILTER
        show(isStacked = true)

        // When
        onNodeWithContentDescription("Choose Sort or Filter").performClick()
        onNodeWithText("Sort").performClick()

        // Then
        assertEquals(listOf("sort"), calls)
        onNodeWithContentDescription("Sort").assertIsDisplayed()
    }
}
