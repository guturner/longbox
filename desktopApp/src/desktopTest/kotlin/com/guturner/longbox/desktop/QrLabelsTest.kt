package com.guturner.longbox.desktop

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.guturner.longbox.ui.QrLabelLayout
import java.awt.Color
import java.awt.Font
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class QrLabelsTest {

    private val deepLink = "longbox://containers/7c9e6679-7425-40de-944b-e07fc1f90ae7"
    private val size = 512

    /** A plain square logo, standing in for the bundled publisher logos. */
    private val logo: ByteArray = ByteArrayOutputStream().also { out ->
        val img = BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB)
        img.createGraphics().apply {
            color = Color.RED
            fillRect(0, 0, 64, 64)
            dispose()
        }
        ImageIO.write(img, "png", out)
    }.toByteArray()

    private fun decode(img: BufferedImage): String {
        val pixels = img.getRGB(0, 0, img.width, img.height, null, 0, img.width)
        val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(img.width, img.height, pixels)))
        return QRCodeReader().decode(bitmap, mapOf(DecodeHintType.TRY_HARDER to true)).text
    }

    /** The layout [drawQrLabel] used for [text], measured the same way. */
    private fun layoutFor(
        text: String,
        textAbove: Boolean,
    ): QrLabelLayout {
        val g = BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics()
        g.font = Font(Font.SANS_SERIF, Font.BOLD, QrLabelLayout.fontSize(size).toInt())
        val fm = g.fontMetrics
        return QrLabelLayout.of(size, true, fm.stringWidth(text).toFloat(), fm.height.toFloat(), textAbove).also { g.dispose() }
    }

    /** True when no pixel in the [margin] wide band just inside the panel's edge is dark. */
    private fun panelEdgeIsClear(
        img: BufferedImage,
        layout: QrLabelLayout,
        margin: Int,
    ): Boolean {
        val p = layout.panel
        for (x in p.left until p.right) {
            for (y in p.top until p.bottom) {
                val inBand = x < p.left + margin || x >= p.right - margin || y < p.top + margin || y >= p.bottom - margin
                if (inBand && Color(img.getRGB(x, y)).red < 128) return false
            }
        }
        return true
    }

    @Test
    fun testLongTextKeepsClearOfTheCodeAndTheCodeStillScans() {
        // Given: the longest text the dialog allows, in wide letters
        val text = "WWWWWWWWWW"

        // When
        val img = drawQrLabel(deepLink, size, logo, text, textAbove = false)

        // Then
        assertEquals(deepLink, decode(img))
        assertTrue(panelEdgeIsClear(img, layoutFor(text, false), margin = layoutFor(text, false).padding / 2))
    }

    @Test
    fun testTextAboveTheLogoStillScans() {
        // Given / When
        val img = drawQrLabel(deepLink, size, logo, "Owls", textAbove = true)

        // Then
        assertEquals(deepLink, decode(img))
        assertTrue(panelEdgeIsClear(img, layoutFor("Owls", true), margin = layoutFor("Owls", true).padding / 2))
    }

    @Test
    fun testTextAboveDrawsTheTextOverTheLogo() {
        // Given
        val layout = layoutFor("Owls", textAbove = true)

        // When
        val img = drawQrLabel(deepLink, size, logo, "Owls", textAbove = true)

        // Then: red logo pixels below the text row, none in it
        val text = layout.text!!
        val logoBox = layout.logo!!
        assertTrue(Color(img.getRGB(size / 2, logoBox.top + logoBox.height / 2)).red > 200)
        assertTrue((text.left until text.right).none { x -> Color(img.getRGB(x, text.top + 1)).let { it.red > 200 && it.green < 80 } })
    }

    @Test
    fun testOutputSizeScans() {
        // Given / When: the size the label is saved and printed at
        val img = drawQrLabel(deepLink, 1024, logo, "Court Owls", textAbove = false)

        // Then
        assertEquals(deepLink, decode(img))
    }

    @Test
    fun testPlainCodeScans() {
        assertEquals(deepLink, decode(drawQrLabel(deepLink, size, null, null, textAbove = false)))
    }

    @Test
    fun testALogoOrTextAloneStillScans() {
        listOf(logo to null, null to "Owls").forEach { (image, text) ->
            assertEquals(deepLink, decode(drawQrLabel(deepLink, size, image, text, textAbove = false)))
        }
    }
}
