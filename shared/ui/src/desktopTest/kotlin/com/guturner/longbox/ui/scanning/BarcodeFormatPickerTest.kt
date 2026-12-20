package com.guturner.longbox.ui.scanning

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.scanning.constants.ComicBookBarcodeFormat
import kotlin.test.Test
import kotlin.test.assertEquals

/** The scanner's barcode format dropdown (FIX-101). */
@OptIn(ExperimentalTestApi::class)
class BarcodeFormatPickerTest {

    @Test
    fun testDefaultIsTwelvePlusFive() {
        assertEquals(ComicBookBarcodeFormat.UPC_WITH_5_DIGIT_ADD_ON, ComicBookBarcodeFormat.DEFAULT)
        assertEquals(5, ComicBookBarcodeFormat.DEFAULT.addOnLength)
        assertEquals(2, ComicBookBarcodeFormat.UPC_WITH_2_DIGIT_ADD_ON.addOnLength)
    }

    @Test
    fun testPickingAFormatReportsItAndShowsIt() = runComposeUiTest {
        // Given
        var format by mutableStateOf(ComicBookBarcodeFormat.DEFAULT)
        setContent { BarcodeFormatPicker(format, onFormat = { format = it }) }
        onNodeWithText("12 + 5").assertIsDisplayed()

        // When: the dropdown is opened and 12 + 2 picked
        onNodeWithText("12 + 5").performClick()
        onNodeWithText("12 + 5 · Direct market, most comics").assertIsDisplayed()
        onNodeWithText("12 + 2 · 1970s–80s newsstand, such as Marvel").performClick()

        // Then
        assertEquals(ComicBookBarcodeFormat.UPC_WITH_2_DIGIT_ADD_ON, format)
        onNodeWithText("12 + 2").assertIsDisplayed()

        // When: back to 12 + 5
        onNodeWithText("12 + 2").performClick()
        onNodeWithText("12 + 5 · Direct market, most comics").performClick()

        // Then
        assertEquals(ComicBookBarcodeFormat.UPC_WITH_5_DIGIT_ADD_ON, format)
    }
}
