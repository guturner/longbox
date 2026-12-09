package com.guturner.longbox.ui.sorting

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.Container
import kotlin.test.Test
import kotlin.test.assertEquals

/** FEAT-37: names are optional; a container left unnamed names itself from the titles inside. */
@OptIn(ExperimentalTestApi::class)
class ContainerNameDialogsTest {

    private val typed = Container(ContainerId("c1"), "Keepers", ContainerKind.SHORT_BOX, entryCount = 0, createdAtEpochMillis = 0)
    private val auto = typed.copy(name = "BATMA-SUISQ", isAutoNamed = true)

    private val created = mutableListOf<Pair<String, ContainerKind>>()
    private val renamed = mutableListOf<String>()

    @Test
    fun testCreateWithoutANameIsAllowed() = runComposeUiTest {
        // Given
        setContent { CreateContainerDialog(onCreate = { name, kind -> created += name to kind }, onDismiss = {}) }
        onNodeWithText(AUTO_NAME_HINT).assertIsDisplayed()
        assertEquals(1, onNodeWithText(AUTO_NAME_HINT).lineCount(), "The hint must stay on one line under the field")

        // When: nothing typed
        onNodeWithText("Create").assertIsEnabled().performClick()

        // Then: blank, so the server names it
        assertEquals(listOf("" to ContainerKind.SHORT_BOX), created)
    }

    @Test
    fun testCreateTrimsATypedName() = runComposeUiTest {
        // Given
        setContent { CreateContainerDialog(onCreate = { name, kind -> created += name to kind }, onDismiss = {}) }

        // When
        onNode(hasSetTextAction()).performTextInput("  Keepers  ")
        onNodeWithText("Long Box (up to 300 comics)").performClick()
        onNodeWithText("Create").performClick()

        // Then
        assertEquals(listOf("Keepers" to ContainerKind.LONG_BOX), created)
    }

    @Test
    fun testRenamingAnAutoNamedContainerKeepsItAutomaticUnlessANameIsTyped() = runComposeUiTest {
        // Given: opens empty, with the current auto name in the hint
        setContent { RenameContainerDialog(auto, onRename = { renamed += it }, onDismiss = {}) }
        onNodeWithText(autoNamedHint("BATMA-SUISQ")).assertIsDisplayed()
        assertEquals(1, onNodeWithText(autoNamedHint("BATMA-SUISQ")).lineCount())

        // When: saved without typing
        onNodeWithText("Rename").performClick()

        // Then
        assertEquals(listOf(""), renamed)
    }

    @Test
    fun testClearingATypedNameGoesBackToAutomatic() = runComposeUiTest {
        // Given
        setContent { RenameContainerDialog(typed, onRename = { renamed += it }, onDismiss = {}) }
        onNodeWithText(AUTO_NAME_HINT).assertIsDisplayed()

        // When
        onNode(hasSetTextAction()).performTextClearance()
        onNodeWithText("Rename").performClick()

        // Then
        assertEquals(listOf(""), renamed)
    }

    @Test
    fun testRenamingToATypedName() = runComposeUiTest {
        // Given
        setContent { RenameContainerDialog(auto, onRename = { renamed += it }, onDismiss = {}) }

        // When
        onNode(hasSetTextAction()).performTextInput(" Bat Box ")
        onNodeWithText("Rename").performClick()

        // Then
        assertEquals(listOf("Bat Box"), renamed)
    }

    /** How many lines a text node was laid out on. */
    private fun SemanticsNodeInteraction.lineCount(): Int {
        val layouts = mutableListOf<TextLayoutResult>()
        fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        return layouts.first().lineCount
    }
}
