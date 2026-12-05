package com.guturner.longbox.android

import com.google.zxing.BarcodeFormat
import com.google.zxing.oned.EAN13Writer
import com.google.zxing.oned.UPCAWriter
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.fail

class ComicBarcodeDecoderTest {

    private val decoder = ComicBarcodeDecoder()

    @Test
    fun testDecodesMainCodeAndAddOn() {
        // Given: a direct-market comic barcode — UPC-A plus the 5-digit issue/cover/printing add-on
        val (luma, width, height) = drawBarcode(upcA("759606095582"), addOn = "00111")

        // When
        val read = decoder.decode(luma, width, height)

        // Then: the add-on comes through, which is the reason this app uses ZXing over ML Kit
        assertEquals(ComicBarcodeRead("759606095582", "00111"), read)
    }

    @Test
    fun testFindsAddOnWhoseBarsAreShorterThanTheMainBars() {
        // Given: as printed on a real comic — the add-on's bars only cover the bottom part, so the
        // middle line, where ZXing starts reading, passes above them
        val (luma, width, height) = drawBarcode(upcA("759606095582"), addOn = "05011", barHeight = 120, addOnBarsFrom = 0.65)

        // When
        val read = decoder.decode(luma, width, height)

        // Then: the add-on is still found, by reading further down
        assertEquals(ComicBarcodeRead("759606095582", "05011"), read)
    }

    @Test
    fun testFindsAddOnWhenOnlyTheTopOfTheFrameCrossesIt() {
        // Given: the add-on's bars only cover the top part of the frame
        val (upright, width, height) = drawBarcode(upcA("759606095582"), addOn = "00111", barHeight = 120, addOnBarsFrom = 0.65)
        var flipped = Triple(upright, width, height)
        repeat(2) { flipped = ComicBarcodeDecoder.rotate90(flipped.first, flipped.second, flipped.third) }

        // When: read upside down, so the add-on is now above the middle line
        val read = decoder.decode(flipped.first, flipped.second, flipped.third)

        // Then: the search looks above as well as below
        assertEquals(ComicBarcodeRead("759606095582", "00111"), read)
    }

    @Test
    fun testDecodesVariantCoverAddOn() {
        // Given: Cover B, second printing (4th digit = cover, 5th = printing)
        val (luma, width, height) = drawBarcode(upcA("759606095582"), addOn = "00122")

        // When
        val read = decoder.decode(luma, width, height)

        // Then
        assertEquals("00122", read?.addOn)
    }

    @Test
    fun testDecodesMainCodeWithoutAddOn() {
        // Given: a pre-1990s book with no add-on
        val (luma, width, height) = drawBarcode(upcA("759606095582"), addOn = null)

        // When
        val read = decoder.decode(luma, width, height)

        // Then
        assertEquals(ComicBarcodeRead("759606095582", null), read)
    }

    @Test
    fun testEan13WithLeadingZeroIsReadAsUpcA() {
        // Given: the same code printed as a 13-digit EAN
        val (luma, width, height) = drawBarcode(ean13("0759606095582"), addOn = "00111")

        // When
        val read = decoder.decode(luma, width, height)

        // Then: reported as the 12-digit UPC, so it matches the same comic scanned elsewhere
        assertEquals(ComicBarcodeRead("759606095582", "00111"), read)
    }

    @Test
    fun testBlankFrameReturnsNull() {
        // Given: the camera pointed at a white wall
        val width = 320
        val height = 240

        // When
        val read = decoder.decode(ByteArray(width * height) { WHITE }, width, height)

        // Then
        assertNull(read)
    }

    @Test
    fun testDecoderCanBeReusedAcrossFrames() {
        // Given: one decoder, as the camera's analysis thread uses it
        val (blank, blankWidth, blankHeight) = Triple(ByteArray(320 * 240) { WHITE }, 320, 240)
        val (luma, width, height) = drawBarcode(upcA("759606095582"), addOn = "00111")

        // When: frames with and without a barcode alternate
        val first = decoder.decode(luma, width, height)
        val miss = decoder.decode(blank, blankWidth, blankHeight)
        val second = decoder.decode(luma, width, height)

        // Then: no state leaks from one frame into the next
        assertEquals(first, second)
        assertNull(miss)
    }

    @Test
    fun testRotate90TurnsFrameClockwise() {
        // Given: a 3×2 frame
        //   a b c
        //   d e f
        val luma = byteArrayOf(1, 2, 3, 4, 5, 6)

        // When
        val (rotated, width, height) = ComicBarcodeDecoder.rotate90(luma, width = 3, height = 2)

        // Then: 2×3, turned clockwise
        //   d a
        //   e b
        //   f c
        assertEquals(2, width)
        assertEquals(3, height)
        assertContentEquals(byteArrayOf(4, 1, 5, 2, 6, 3), rotated)
    }

    @Test
    fun testSidewaysFrameIsOnlyReadAfterRotating() {
        // Given: the phone held in portrait, so the bars arrive horizontal
        val (upright, width, height) = drawBarcode(upcA("759606095582"), addOn = "00111")
        val (sideways, sidewaysWidth, sidewaysHeight) = ComicBarcodeDecoder.rotate90(upright, width, height)

        // When / Then: unreadable as-is…
        assertNull(decoder.decode(sideways, sidewaysWidth, sidewaysHeight))

        // …and readable once rotated, which is why the analyzer rotates 90° and 270° frames
        val (turned, turnedWidth, turnedHeight) = ComicBarcodeDecoder.rotate90(sideways, sidewaysWidth, sidewaysHeight)
        assertEquals(ComicBarcodeRead("759606095582", "00111"), decoder.decode(turned, turnedWidth, turnedHeight))
    }

    @Test
    fun testOneRotationDirectionServesBothSidewaysOrientations() {
        // Given: the frame sideways the other way (270°)
        var frame = drawBarcode(upcA("759606095582"), addOn = "00111")
        repeat(3) { frame = ComicBarcodeDecoder.rotate90(frame.first, frame.second, frame.third) }

        // When: the analyzer applies its single clockwise turn
        val (turned, width, height) = ComicBarcodeDecoder.rotate90(frame.first, frame.second, frame.third)

        // Then: upright again, and a 1D symbol reads the same upside down, so 90° is covered too
        assertEquals(ComicBarcodeRead("759606095582", "00111"), decoder.decode(turned, width, height))
    }

    /**
     * Decodes every photo in src/test/resources/barcodes/. The file name is the expected result:
     * `<main code>_<add-on>_<anything>.jpg`, or `<main code>_none_<anything>.jpg` for books without
     * an add-on. See the README in that folder.
     */
    @Test
    fun testRealBarcodePhotos() {
        val dir = javaClass.classLoader?.getResource("barcodes")?.let { File(it.toURI()) }
        val photos = dir?.listFiles { file -> file.extension.lowercase() in PHOTO_EXTENSIONS }.orEmpty().sortedBy { it.name }
        assumeTrue("No barcode photos in src/test/resources/barcodes/ yet", photos.isNotEmpty())

        val failures = photos.mapNotNull { photo ->
            val expected = PHOTO_NAME.matchEntire(photo.name)
                ?: return@mapNotNull "${photo.name}: name must look like 759606095582_00111_description.jpg"
            val expectedRead = ComicBarcodeRead(expected.groupValues[1], expected.groupValues[2].takeUnless { it == "none" })

            val frame = readLuma(photo) ?: return@mapNotNull "${photo.name}: not a readable JPG/PNG"
            // Try as saved, then turned — the same rotation the analyzer applies to sideways frames.
            val read = decoder.decode(frame.first, frame.second, frame.third)
                ?: ComicBarcodeDecoder.rotate90(frame.first, frame.second, frame.third).let { decoder.decode(it.first, it.second, it.third) }

            when {
                read == null -> "${photo.name}: no barcode found"
                read != expectedRead -> "${photo.name}: read ${read.mainCode} ${read.addOn ?: "(no add-on)"}"
                else -> null
            }
        }
        if (failures.isNotEmpty()) fail("${failures.size} of ${photos.size} photos failed:\n" + failures.joinToString("\n"))
    }

    private fun upcA(code: String): BooleanArray = UPCAWriter().encode(code, BarcodeFormat.UPC_A, 0, 1).row()
    private fun ean13(code: String): BooleanArray = EAN13Writer().encode(code, BarcodeFormat.EAN_13, 0, 1).row()

    private fun com.google.zxing.common.BitMatrix.row(): BooleanArray = BooleanArray(width) { x -> get(x, 0) }

    /**
     * Lays out [main] (which already carries ZXing's 9-module quiet zones) followed by the EAN-5 [addOn],
     * the way it's printed on a comic, at [moduleWidth] pixels per module and [barHeight] rows tall.
     */
    private fun drawBarcode(
        main: BooleanArray,
        addOn: String?,
        moduleWidth: Int = 3,
        barHeight: Int = 80,
        /** Where the add-on's bars start, as a fraction of the height; real comics print its digits above it. */
        addOnBarsFrom: Double = 0.0,
    ): Triple<ByteArray, Int, Int> {
        val modules = main + (addOn?.let { ean5(it) + BooleanArray(QUIET_ZONE) } ?: BooleanArray(0))
        val width = modules.size * moduleWidth
        val addOnTopRow = (addOnBarsFrom * barHeight).toInt()
        val luma = ByteArray(width * barHeight) { i ->
            val module = (i % width) / moduleWidth
            val row = i / width
            val inAddOnAboveItsBars = module >= main.size && row < addOnTopRow
            if (modules[module] && !inAddOnAboveItsBars) BLACK else WHITE
        }
        return Triple(luma, width, barHeight)
    }

    /** EAN-5 add-on: start guard 1011, five 7-module digits in an L/G pattern picked by checksum, 01 between digits. */
    private fun ean5(digits: String): BooleanArray {
        val d = digits.map { it.digitToInt() }
        val checksum = (3 * (d[0] + d[2] + d[4]) + 9 * (d[1] + d[3])) % 10
        val bits = "1011" + d.zip(EAN5_PARITY[checksum].toList()) { digit, parity -> (if (parity == 'G') G_CODES else L_CODES)[digit] }.joinToString("01")
        return BooleanArray(bits.length) { bits[it] == '1' }
    }

    /**
     * Reads a JPG/PNG as one brightness byte per pixel, like the camera's Y plane. Unit tests run on the
     * desktop JVM, which has javax.imageio, but compile against android.jar, which doesn't — so it's
     * reached by reflection rather than imported.
     */
    private fun readLuma(photo: File): Triple<ByteArray, Int, Int>? {
        val image = Class.forName("javax.imageio.ImageIO").getMethod("read", File::class.java).invoke(null, photo) ?: return null
        val bufferedImage = image.javaClass
        val width = bufferedImage.getMethod("getWidth").invoke(image) as Int
        val height = bufferedImage.getMethod("getHeight").invoke(image) as Int
        val rgb = IntArray(width * height)
        val int = Int::class.javaPrimitiveType!!
        // BufferedImage.getRGB(startX, startY, w, h, rgbArray, offset, scansize)
        bufferedImage.getMethod("getRGB", int, int, int, int, IntArray::class.java, int, int)
            .invoke(image, 0, 0, width, height, rgb, 0, width)
        return Triple(ByteArray(rgb.size) { luma(rgb[it]) }, width, height)
    }

    private fun luma(rgb: Int): Byte {
        val r = rgb shr 16 and 0xFF
        val g = rgb shr 8 and 0xFF
        val b = rgb and 0xFF
        return ((r * 299 + g * 587 + b * 114) / 1000).toByte()
    }

    private companion object {
        const val BLACK: Byte = 0
        const val WHITE: Byte = -1 // 255 as an unsigned byte
        const val QUIET_ZONE = 9

        val PHOTO_EXTENSIONS = setOf("jpg", "jpeg", "png")
        val PHOTO_NAME = Regex("""(\d{12,13})_(\d{5}|none)(?:_[^.]*)?\.(?:jpe?g|png)""", RegexOption.IGNORE_CASE)

        // EAN-5 tables, from the GS1 add-on symbol spec (cross-checked against the 52495 worked example).
        val L_CODES = listOf("0001101", "0011001", "0010011", "0111101", "0100011", "0110001", "0101111", "0111011", "0110111", "0001011")
        val G_CODES = listOf("0100111", "0110011", "0011011", "0100001", "0011101", "0111001", "0000101", "0010001", "0001001", "0010111")
        val EAN5_PARITY = listOf("GGLLL", "GLGLL", "GLLGL", "GLLLG", "LGGLL", "LLGGL", "LLLGG", "LGLGL", "LGLLG", "LLGLG")
    }
}
