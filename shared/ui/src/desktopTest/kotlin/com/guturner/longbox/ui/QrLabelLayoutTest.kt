package com.guturner.longbox.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QrLabelLayoutTest {

    private val size = 512

    /** True when [inner] sits inside [outer] with at least [gap] clear on every side. */
    private fun fitsWithGap(
        inner: QrLabelBox,
        outer: QrLabelBox,
        gap: Int,
    ) = inner.left - outer.left >= gap &&
        outer.right - inner.right >= gap &&
        inner.top - outer.top >= gap &&
        outer.bottom - inner.bottom >= gap

    @Test
    fun testTextWiderThanTheLogoWidensThePanelSoItKeepsItsPadding() {
        // Given: text wider than the 92px logo, the case in FIX-79's screenshot
        val layout = QrLabelLayout.of(size, hasLogo = true, textWidth = 140f, textHeight = 32f)

        // Then
        val text = assertNotNull(layout.text)
        assertEquals(140, text.width)
        assertTrue(fitsWithGap(text, layout.panel, layout.padding), "Text keeps its padding from the QR code: $layout")
        assertTrue(fitsWithGap(assertNotNull(layout.logo), layout.panel, layout.padding))
        assertEquals(1f, layout.textScale)
    }

    @Test
    fun testTextNarrowerThanTheLogoLeavesThePanelSizedToTheLogo() {
        // Given / When
        val layout = QrLabelLayout.of(size, hasLogo = true, textWidth = 40f, textHeight = 32f)

        // Then
        val logo = assertNotNull(layout.logo)
        assertEquals(logo.width + layout.padding * 2, layout.panel.width)
    }

    @Test
    fun testTextBelowSitsUnderTheLogoWithPaddingBetween() {
        // Given / When
        val layout = QrLabelLayout.of(size, hasLogo = true, textWidth = 100f, textHeight = 32f)

        // Then
        val logo = assertNotNull(layout.logo)
        val text = assertNotNull(layout.text)
        assertEquals(logo.bottom + layout.padding, text.top)
    }

    @Test
    fun testTextAboveSitsOverTheLogoWithPaddingBetween() {
        // Given / When
        val layout = QrLabelLayout.of(size, hasLogo = true, textWidth = 100f, textHeight = 32f, textAbove = true)

        // Then
        val logo = assertNotNull(layout.logo)
        val text = assertNotNull(layout.text)
        assertEquals(layout.panel.top + layout.padding, text.top)
        assertEquals(text.bottom + layout.padding, logo.top)
        assertTrue(fitsWithGap(logo, layout.panel, layout.padding))
    }

    @Test
    fun testTextTooWideShrinksToFit() {
        // Given: ten wide characters
        val layout = QrLabelLayout.of(size, hasLogo = true, textWidth = 300f, textHeight = 32f)

        // Then
        val text = assertNotNull(layout.text)
        assertEquals(QrLabelLayout.maxTextWidth(size), text.width)
        assertTrue(layout.textScale < 1f)
        assertTrue(fitsWithGap(text, layout.panel, layout.padding))
    }

    @Test
    fun testThePanelStaysSmallEnoughForErrorCorrectionToReadPast() {
        // Given: the widest text, shrunk, under a logo
        val layout = QrLabelLayout.of(size, hasLogo = true, textWidth = 1_000f, textHeight = 32f)

        // Then: level H recovers about 30% of the code; leave a wide margin
        val share = layout.panel.width.toFloat() * layout.panel.height / (size * size)
        assertTrue(share < 0.15f, "Panel covers $share of the label")
    }

    @Test
    fun testThePanelIsCentered() {
        // Given / When
        val layout = QrLabelLayout.of(size, hasLogo = true, textWidth = 150f, textHeight = 32f)

        // Then
        assertTrue(kotlin.math.abs(layout.panel.left - (size - layout.panel.right)) <= 1)
        assertTrue(kotlin.math.abs(layout.panel.top - (size - layout.panel.bottom)) <= 1)
    }

    @Test
    fun testLogoOnly() {
        // Given / When
        val layout = QrLabelLayout.of(size, hasLogo = true)

        // Then
        assertNull(layout.text)
        val logo = assertNotNull(layout.logo)
        assertEquals(logo.height + layout.padding * 2, layout.panel.height)
    }

    @Test
    fun testTextOnly() {
        // Given / When
        val layout = QrLabelLayout.of(size, hasLogo = false, textWidth = 100f, textHeight = 32f)

        // Then
        assertNull(layout.logo)
        val text = assertNotNull(layout.text)
        assertTrue(fitsWithGap(text, layout.panel, layout.padding))
        assertEquals(text.height + layout.padding * 2, layout.panel.height)
    }

    @Test
    fun testLabelFileNames() {
        assertEquals("longbox-label-1-1-court-of-owls.png", qrLabelFileName("1.1 - Court of Owls"))
        assertEquals("longbox-label-batman-a-c.png", qrLabelFileName("Batman: A–C"))
        assertEquals("longbox-label.png", qrLabelFileName("  ★ "))
    }
}
