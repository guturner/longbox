package com.guturner.longbox.ui.sorting

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithTag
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
import kotlin.test.assertTrue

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

    @Test
    fun testNewContainerIsNoWiderThanItsNameField() = runComposeUiTest {
        // Given / When: a desktop-sized window, where the dialog used to stretch to fit the hint (FIX-71)
        setContent { CreateContainerDialog(onCreate = { _, _ -> }, onDismiss = {}) }

        // Then
        onNodeWithTag(CREATE_CONTAINER_DIALOG_TAG).assertWidthIsEqualTo(CONTAINER_NAME_DIALOG_WIDTH)
        assertEquals(1, onNodeWithText(AUTO_NAME_HINT).lineCount(), "The hint shrinks to fit rather than wrapping")
        onNodeWithText("Long Box (up to 300 comics)").assertIsDisplayed()
        assertEquals(1, onNodeWithText("Long Box (up to 300 comics)").lineCount())
    }

    @Test
    fun testRenameContainerIsNoWiderThanItsNameField() = runComposeUiTest {
        // Given / When
        setContent { RenameContainerDialog(auto, onRename = {}, onDismiss = {}) }

        // Then
        onNodeWithTag(RENAME_CONTAINER_DIALOG_TAG).assertWidthIsEqualTo(CONTAINER_NAME_DIALOG_WIDTH)
        assertEquals(1, onNodeWithText(autoNamedHint("BATMA-SUISQ")).lineCount())
    }

    @Test
    fun testTheNameDialogWidthFitsAPhone() {
        // A 360dp-wide phone, less the platform's dialog margins, still holds it
        assertTrue(CONTAINER_NAME_DIALOG_WIDTH.value <= 328f)
    }

    /** How many lines a text node was laid out on. */
    private fun SemanticsNodeInteraction.lineCount(): Int {
        val layouts = mutableListOf<TextLayoutResult>()
        fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        return layouts.first().lineCount
    }
}
