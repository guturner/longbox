package com.guturner.longbox.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** FIX-78: every search box looks and clears the same way. */
@OptIn(ExperimentalTestApi::class)
class SearchTextFieldTest {

    @Test
    fun testShowsItsPlaceholderAndNoClearButtonWhenEmpty() = runComposeUiTest {
        // Given
        setContent { SearchTextField(value = "", onValueChange = {}, placeholder = "Search titles…") }

        // Then
        onNodeWithText("Search titles…").assertIsDisplayed()
        onNodeWithContentDescription("Clear search").assertDoesNotExist()
    }

    @Test
    fun testClearButtonEmptiesIt() = runComposeUiTest {
        // Given: something typed
        var text = ""
        setContent {
            var value by remember { mutableStateOf("") }
            SearchTextField(value = value, onValueChange = {
                value = it
                text = it
            }, placeholder = "Search titles…")
        }
        onNode(hasSetTextAction()).performTextInput("saga")
        assertEquals("saga", text)

        // When
        onNodeWithContentDescription("Clear search").performClick()

        // Then
        assertEquals("", text)
        onNodeWithContentDescription("Clear search").assertDoesNotExist()
    }
}
