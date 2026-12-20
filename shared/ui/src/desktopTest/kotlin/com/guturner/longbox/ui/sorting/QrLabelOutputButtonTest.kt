package com.guturner.longbox.ui.sorting

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.ui.QrLabelOutput
import com.guturner.longbox.ui.QrLabelOutputKind
import com.guturner.longbox.ui.QrLabelOutputResult
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class QrLabelOutputButtonTest {

    private class FakeOutput(
        override val kind: QrLabelOutputKind,
        var result: QrLabelOutputResult = QrLabelOutputResult.DONE,
    ) : QrLabelOutput {
        val handedOff = mutableListOf<Pair<ImageBitmap, String>>()
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun output(
            label: ImageBitmap,
            fileName: String,
        ): QrLabelOutputResult {
            gate?.await()
            handedOff += label to fileName
            return result
        }
    }

    private val label = ImageBitmap(4, 4)

    @Test
    fun testSaveHandsOffTheFullSizeLabel() = runComposeUiTest {
        // Given
        val output = FakeOutput(QrLabelOutputKind.SAVE)
        setContent { QrLabelOutputButton(output, fileName = "longbox-label-owls.png", render = { label }) }

        // When
        onNodeWithText("Save label").performClick()

        // Then
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Label saved")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(listOf(label to "longbox-label-owls.png"), output.handedOff)
    }

    @Test
    fun testPrintSaysItWentToThePrinter() = runComposeUiTest {
        // Given
        val output = FakeOutput(QrLabelOutputKind.PRINT)
        setContent { QrLabelOutputButton(output, fileName = "longbox-label.png", render = { label }) }

        // When
        onNodeWithText("Print label").performClick()

        // Then
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Label sent to the printer")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun testTheButtonIsDisabledWhileTheDialogIsOpen() = runComposeUiTest {
        // Given: the save dialog is still up
        val output = FakeOutput(QrLabelOutputKind.SAVE).apply { gate = CompletableDeferred() }
        setContent { QrLabelOutputButton(output, fileName = "longbox-label.png", render = { label }) }

        // When
        onNodeWithText("Save label").performClick()

        // Then
        waitUntil(timeoutMillis = 5_000) { runCatching { onNodeWithText("Save label").assertIsNotEnabled() }.isSuccess }
        output.gate!!.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Label saved")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun testARenderFailureIsReportedWithoutHandingAnythingOff() = runComposeUiTest {
        // Given
        val output = FakeOutput(QrLabelOutputKind.PRINT)
        setContent { QrLabelOutputButton(output, fileName = "longbox-label.png", render = { null }) }

        // When
        onNodeWithText("Print label").performClick()

        // Then
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Couldn't print the label")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(output.handedOff.isEmpty())
    }

    @Test
    fun testMessages() {
        assertEquals("Label saved", QrLabelOutputResult.DONE.message(QrLabelOutputKind.SAVE))
        assertEquals("Label sent to the printer", QrLabelOutputResult.DONE.message(QrLabelOutputKind.PRINT))
        assertEquals("Couldn't save the label", QrLabelOutputResult.FAILED.message(QrLabelOutputKind.SAVE))
        assertEquals("Couldn't print the label", QrLabelOutputResult.FAILED.message(QrLabelOutputKind.PRINT))
        assertNull(QrLabelOutputResult.CANCELLED.message(QrLabelOutputKind.SAVE))
        assertEquals("Save label", QrLabelOutputKind.SAVE.buttonText())
        assertEquals("Print label", QrLabelOutputKind.PRINT.buttonText())
    }
}
