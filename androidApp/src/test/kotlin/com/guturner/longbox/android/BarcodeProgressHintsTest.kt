package com.guturner.longbox.android

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The red-then-green barcode hints over the scan window (FIX-101): what they say, how big they are, and their colour. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Compose's test rule drives input through Espresso, which still calls InputManager.getInstance(), gone in SDK 37.
@Config(sdk = [36])
class BarcodeProgressHintsTest {
    @get:Rule
    val compose = createComposeRule()

    private val width = 300.dp

    /** How many of the hint's pixels are mostly [channel] (red or green): its bars and digits. */
    private fun inked(channel: (Color) -> Float): Int {
        val pixels = compose.onNodeWithTag(HINT).captureToImage().toPixelMap()
        var count = 0
        for (x in 0 until pixels.width) {
            for (y in 0 until pixels.height) {
                val pixel = pixels[x, y]
                if (channel(pixel) > 0.5f && listOf(pixel.red, pixel.green, pixel.blue).count { it > 0.5f } == 1) count++
            }
        }
        return count
    }

    @Test
    fun testTheMainHintIsRedUntilTheBarcodeIsFoundThenGreen() {
        // Given
        var found by mutableStateOf(false)
        compose.setContent { MainCodeHint(found = found, width = width, modifier = Modifier.testTag(HINT)) }

        // Then: red while looking
        compose.onNodeWithContentDescription("Looking for the barcode").assertWidthIsEqualTo(width).assertHeightIsEqualTo(mainCodeHintHeight(width))
        assertTrue(inked { it.red } > 0)
        assertEquals(0, inked { it.green })

        // When
        found = true
        compose.waitForIdle()

        // Then: green once found
        compose.onNodeWithContentDescription("Barcode found").assertExists()
        assertTrue(inked { it.green } > 0)
        assertEquals(0, inked { it.red })
    }

    @Test
    fun testTheAddOnHintIsRedUntilTheAddOnIsFoundThenGreen() {
        // Given
        var found by mutableStateOf(false)
        compose.setContent { AddOnHint(found = found, width = width, modifier = Modifier.testTag(HINT)) }

        // Then
        compose.onNodeWithContentDescription("Looking for the small add-on code").assertHeightIsEqualTo(addOnHintHeight(width))
        assertTrue(inked { it.red } > 0)

        // When
        found = true
        compose.waitForIdle()

        // Then
        compose.onNodeWithContentDescription("Add-on code found").assertExists()
        assertTrue(inked { it.green } > 0)
        assertEquals(0, inked { it.red })
    }

    @Test
    fun testANewsstandAddOnHintIsNarrowerButAsTall() {
        // Given: a 1976-1993 newsstand code's 2-digit add-on, drawn at its share of the window (FIX-101)
        val twoDigitWidth = width * (addOnHintShare(2) / addOnHintShare(5))
        compose.setContent { AddOnHint(found = false, width = twoDigitWidth, addOnLength = 2, modifier = Modifier.testTag(HINT)) }

        // Then: drawn with the same bar width as a 5-digit one, so as tall
        assertTrue(addOnHintShare(2) < addOnHintShare(5))
        compose.onNodeWithTag(HINT).assertWidthIsEqualTo(twoDigitWidth).assertHeightIsEqualTo(addOnHintHeight(twoDigitWidth, 2))
        assertEquals(addOnHintHeight(width).value, addOnHintHeight(twoDigitWidth, 2).value, 0.5f)
    }

    private companion object {
        const val HINT = "hint"
    }
}
