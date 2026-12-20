package com.guturner.longbox.android

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class BarcodeHintArtTest {

    @Test
    fun testHintsAreDrawnFromABarcodeTheScannerReads() {
        // Given: the full symbol the two hints are cut from, laid out as on a comic
        val modules = QUIET + BarcodeHintArt.upcA(BarcodeHintArt.SAMPLE_UPC) + QUIET + BarcodeHintArt.addOn + QUIET
        val width = modules.size * MODULE_PX
        val luma = ByteArray(width * HEIGHT) { i -> if (modules[(i % width) / MODULE_PX]) 0 else -1 }

        // When
        val read = ComicBarcodeDecoder().decode(luma, width, HEIGHT)

        // Then: the hints show real encodings of the sample digits printed next to them
        assertEquals(ComicBarcodeRead(BarcodeHintArt.SAMPLE_UPC, BarcodeHintArt.SAMPLE_ADD_ON), read)
    }

    @Test
    fun testPeriodicalHintIsDrawnFromABarcodeTheScannerReads() {
        // Given: the 12 + 2 hint's symbol (FIX-101)
        val modules = QUIET + BarcodeHintArt.upcA(BarcodeHintArt.SAMPLE_UPC) + QUIET + BarcodeHintArt.periodicalAddOn + QUIET
        val width = modules.size * MODULE_PX
        val luma = ByteArray(width * HEIGHT) { i -> if (modules[(i % width) / MODULE_PX]) 0 else -1 }

        // When
        val read = ComicBarcodeDecoder().decode(luma, width, HEIGHT)

        // Then
        assertEquals(ComicBarcodeRead(BarcodeHintArt.SAMPLE_UPC, BarcodeHintArt.SAMPLE_PERIODICAL_ADD_ON), read)
    }

    @Test
    fun testEveryTwoDigitAddOnParityReads() {
        // Given: one value for each of EAN-2's four parity patterns
        for (digits in listOf("04", "01", "02", "11")) {
            val modules = QUIET + BarcodeHintArt.upcA(BarcodeHintArt.SAMPLE_UPC) + QUIET + BarcodeHintArt.ean2(digits) + QUIET
            val width = modules.size * MODULE_PX
            val luma = ByteArray(width * HEIGHT) { i -> if (modules[(i % width) / MODULE_PX]) 0 else -1 }

            // When / Then
            assertEquals(digits, ComicBarcodeDecoder().decode(luma, width, HEIGHT)?.addOn)
        }
    }

    @Test
    fun testPeriodicalAddOnLayout() {
        // Given / When
        val addOn = BarcodeHintArt.periodicalAddOn

        // Then: 20 modules, the start guard, then one 01 separator between the two digits
        assertEquals(BarcodeHintArt.PERIODICAL_ADD_ON_MODULES, addOn.size)
        assertEquals(20, addOn.size)
        assertContentEquals("1011".map { it == '1' }.toBooleanArray(), addOn.copyOfRange(0, 4))
        val separator = BarcodeHintArt.addOnDigitStart(0) + 7
        assertContentEquals(booleanArrayOf(false, true), addOn.copyOfRange(separator, separator + 2))
    }

    @Test
    fun testHintPicksTheAddOnForTheFormat() {
        assertEquals(BarcodeHintArt.SAMPLE_ADD_ON, BarcodeHintArt.sampleAddOn(5))
        assertEquals(BarcodeHintArt.SAMPLE_PERIODICAL_ADD_ON, BarcodeHintArt.sampleAddOn(2))
        assertContentEquals(BarcodeHintArt.periodicalAddOn, BarcodeHintArt.addOnBars(2))
        assertContentEquals(BarcodeHintArt.addOn, BarcodeHintArt.addOnBars(5))
        assertEquals(ADD_ON_HINT_SHARE * 20 / 47, addOnHintShare(2))
        assertEquals(ADD_ON_HINT_SHARE, addOnHintShare(5))
    }

    @Test
    fun testEan2RejectsAnythingButTwoDigits() {
        assertFailsWith<IllegalArgumentException> { BarcodeHintArt.ean2("1") }
        assertFailsWith<IllegalArgumentException> { BarcodeHintArt.ean2("0a") }
    }

    @Test
    fun testUpcLongBarsAreTheGuardsAndOuterDigits() {
        // Given / When
        val upc = BarcodeHintArt.upc
        val long = (0 until BarcodeHintArt.UPC_MODULES).filter(BarcodeHintArt::isLongUpcModule)

        // Then: start guard + number system, middle guard, check digit + end guard
        assertEquals(BarcodeHintArt.UPC_MODULES, upc.size)
        assertEquals((0..9) + (45..49) + (85..94), long)
        assertContentEquals("1010111011".map { it == '1' }.toBooleanArray(), upc.copyOfRange(0, 10), "Start guard, then 7 in L-code")
        assertContentEquals("01010".map { it == '1' }.toBooleanArray(), upc.copyOfRange(45, 50), "Middle guard")
    }

    @Test
    fun testUpcDigitPositionsSkipTheMiddleGuard() {
        assertEquals(10, BarcodeHintArt.upcDigitStart(0))
        assertEquals(38, BarcodeHintArt.upcDigitStart(4))
        assertEquals(50, BarcodeHintArt.upcDigitStart(5))
        assertEquals(78, BarcodeHintArt.upcDigitStart(9))
    }

    @Test
    fun testAddOnLayout() {
        // Given / When
        val addOn = BarcodeHintArt.addOn

        // Then: 47 modules, each digit followed by the 01 separator
        assertEquals(BarcodeHintArt.ADD_ON_MODULES, addOn.size)
        assertEquals(47, addOn.size)
        for (i in 0 until 4) {
            val separator = BarcodeHintArt.addOnDigitStart(i) + 7
            assertContentEquals(booleanArrayOf(false, true), addOn.copyOfRange(separator, separator + 2))
        }
    }

    @Test
    fun testEan5RejectsAnythingButFiveDigits() {
        assertFailsWith<IllegalArgumentException> { BarcodeHintArt.ean5("0011") }
        assertFailsWith<IllegalArgumentException> { BarcodeHintArt.ean5("0011a") }
    }

    private companion object {
        const val MODULE_PX = 3
        const val HEIGHT = 60
        val QUIET = BooleanArray(9)
    }
}
