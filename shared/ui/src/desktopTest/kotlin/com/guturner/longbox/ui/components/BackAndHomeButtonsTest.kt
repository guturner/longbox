package com.guturner.longbox.ui.components

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class BackAndHomeButtonsTest {

    @Test
    fun testBackGoesBack() = runComposeUiTest {
        // Given
        val clicks = mutableListOf<String>()
        setContent { BackAndHomeButtons(onBack = { clicks += "back" }, onGoHome = { clicks += "home" }) }

        // When
        onNodeWithContentDescription("Back").performClick()

        // Then
        assertEquals(listOf("back"), clicks)
    }

    @Test
    fun testTheLogoGoesHome() = runComposeUiTest {
        // Given
        val clicks = mutableListOf<String>()
        setContent { BackAndHomeButtons(onBack = { clicks += "back" }, onGoHome = { clicks += "home" }) }

        // When
        onNodeWithContentDescription("Home").performClick()

        // Then
        assertEquals(listOf("home"), clicks)
    }
}
