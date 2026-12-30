package com.guturner.longbox.domain.scanning.entities

import com.guturner.longbox.domain.common.ComicBookBarcodeError
import com.guturner.longbox.domain.scanning.results.ComicBookBarcodeParseResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ComicBookBarcodeTest {

    // UPC from Metron's API docs example: 75960609558200111
    private val upc = "759606095582"

    private companion object {
        /** Conan the Barbarian, Marvel's newsstand UPC (FIX-101's photos): 0 71486 02498 9. */
        const val CONAN_UPC = "071486024989"
    }

    @Test
    fun testParseUpcWithSeparateAddOn() {
        // Given / When
        val result = ComicBookBarcode.parse(upc, "00111")

        // Then
        val barcode = assertIs<ComicBookBarcodeParseResult.Valid>(result).barcode
        assertEquals("75960609558200111", barcode.fullBarcode)
        assertEquals(1, barcode.issueNumberHint)
        assertEquals(1, barcode.coverVariant)
        assertEquals(1, barcode.printing)
        assertTrue(barcode.isCoverA)
    }

    @Test
    fun testParseSingle17DigitString() {
        // Given / When
        val result = ComicBookBarcode.parse("75960609558215023")

        // Then
        val barcode = assertIs<ComicBookBarcodeParseResult.Valid>(result).barcode
        assertEquals("15023", barcode.supplement)
        assertEquals(150, barcode.issueNumberHint)
        assertEquals(2, barcode.coverVariant)
        assertEquals(3, barcode.printing)
        assertFalse(barcode.isCoverA)
    }

    @Test
    fun testParseAcceptsEan13WithLeadingZero() {
        // Given / When
        val result = ComicBookBarcode.parse("0$upc", "00111")

        // Then
        val barcode = assertIs<ComicBookBarcodeParseResult.Valid>(result).barcode
        assertEquals(upc, barcode.upc)
    }

    @Test
    fun testParseVariantNormalisesToCoverAKeepingPrinting() {
        // Given / When
        val result = ComicBookBarcode.parse(upc, "00132")

        // Then
        val variant = assertIs<ComicBookBarcodeParseResult.Valid>(result).barcode
        assertEquals("00112", variant.asCoverA().supplement)
    }

    @Test
    fun testLaterPrintingAsFirstPrintingKeepsCover() {
        // Given: Cover B, 2nd printing (FIX-86)
        val second = assertIs<ComicBookBarcodeParseResult.Valid>(ComicBookBarcode.parse(upc, "00122")).barcode

        // Then
        assertFalse(second.isFirstPrinting)
        assertEquals("00121", second.asFirstPrinting().supplement)
        assertEquals("00111", second.asCoverA().asFirstPrinting().supplement)
    }

    @Test
    fun testFirstPrintingAndNoAddOnAreLeftAsTheyAre() {
        // Given
        val first = assertIs<ComicBookBarcodeParseResult.Valid>(ComicBookBarcode.parse(upc, "00111")).barcode
        val bare = assertIs<ComicBookBarcodeParseResult.Valid>(ComicBookBarcode.parse(upc, null)).barcode

        // Then
        assertTrue(first.isFirstPrinting)
        assertEquals(first, first.asFirstPrinting())
        assertTrue(bare.isFirstPrinting)
        assertEquals(bare, bare.asFirstPrinting())
    }

    @Test
    fun testParseRejectsBadCheckDigit() {
        // Given / When
        val result = ComicBookBarcode.parse("759606095583", "00111")

        // Then
        assertEquals(ComicBookBarcodeError.INVALID_CHECK_DIGIT, assertIs<ComicBookBarcodeParseResult.Invalid>(result).error)
    }

    @Test
    fun testParseRejectsWrongLength() {
        // Given / When
        val result = ComicBookBarcode.parse("12345")

        // Then
        assertEquals(ComicBookBarcodeError.INVALID_LENGTH, assertIs<ComicBookBarcodeParseResult.Invalid>(result).error)
    }

    @Test
    fun testParseTwoDigitPeriodicalAddOnIsKept() {
        // Given / When: Conan the Barbarian #131, a February 1982 Marvel newsstand book (FIX-101)
        val result = ComicBookBarcode.parse(CONAN_UPC, "02")

        // Then: kept as the periodical code, not mistaken for an issue/cover/printing supplement
        val barcode = assertIs<ComicBookBarcodeParseResult.Valid>(result).barcode
        assertEquals(ComicBookBarcode(CONAN_UPC, supplement = null, periodicalCode = "02"), barcode)
        assertEquals("02", barcode.addOn)
        assertEquals("07148602498902", barcode.fullBarcode)
        assertNull(barcode.issueNumberHint)
        assertNull(barcode.coverVariant)
        assertNull(barcode.printing)
        assertTrue(barcode.isCoverA)
        assertTrue(barcode.isFirstPrinting)
        assertEquals(barcode, barcode.asCoverA().asFirstPrinting())
    }

    @Test
    fun testParseSingle14DigitString() {
        // Given / When: a periodical scan as the server stores it
        val result = ComicBookBarcode.parse("07148602498908")

        // Then
        assertEquals(ComicBookBarcode(CONAN_UPC, null, periodicalCode = "08"), assertIs<ComicBookBarcodeParseResult.Valid>(result).barcode)
    }

    @Test
    fun testPrintedPeriodicalBarcodeLeavesTheCheckDigitOff() {
        // Given / When: Conan the Barbarian #101, Aug 1979, whose cover prints 0 71486 02498 and 08 (FIX-101)
        val barcode = ComicBookBarcode(CONAN_UPC, null, periodicalCode = "08")

        // Then: as Metron stores it
        assertEquals("0714860249808", barcode.printedPeriodicalBarcode)
        assertNull(ComicBookBarcode(upc, "00111").printedPeriodicalBarcode)
        assertNull(ComicBookBarcode(upc, null).printedPeriodicalBarcode)
    }

    @Test
    fun testParseElevenPrintedDigitsAddsTheCheckDigit() {
        // Given / When: a 1976-1986 newsstand cover's 0 71486 02498, typed as printed, and its 08 (FIX-101)
        val result = ComicBookBarcode.parse("0 71486 02498", "08")

        // Then: the same barcode the camera reads from its bars
        assertEquals(ComicBookBarcode(CONAN_UPC, null, periodicalCode = "08"), assertIs<ComicBookBarcodeParseResult.Valid>(result).barcode)
    }

    @Test
    fun testParseElevenDigitsWithoutAnAddOn() {
        // Given / When
        val result = ComicBookBarcode.parse(upc.dropLast(1))

        // Then
        assertEquals(ComicBookBarcode(upc, null), assertIs<ComicBookBarcodeParseResult.Valid>(result).barcode)
    }

    @Test
    fun testCatalogFormsOfEachKindOfCode() {
        // Given / When / Then: a newsstand code is also tried as printed, without its check digit (FIX-101)
        val newsstand = ComicBookBarcode(CONAN_UPC, null, periodicalCode = "08")
        assertTrue(newsstand.isPeriodical)
        assertEquals(listOf("07148602498908", "0714860249808"), newsstand.catalogForms)
        assertFalse(ComicBookBarcode(upc, "00111").isPeriodical)
        assertEquals(listOf("75960609558200111"), ComicBookBarcode(upc, "00111").catalogForms)
        assertEquals(listOf(upc), ComicBookBarcode(upc, null).catalogForms)
    }

    @Test
    fun testFiveDigitAddOnIsTheSupplementNotAPeriodicalCode() {
        // Given / When
        val barcode = assertIs<ComicBookBarcodeParseResult.Valid>(ComicBookBarcode.parse(upc, "00111")).barcode

        // Then
        assertEquals("00111", barcode.addOn)
        assertNull(barcode.periodicalCode)
    }

    @Test
    fun testParseRejectsNonNumeric() {
        // Given / When
        val result = ComicBookBarcode.parse("75960609558X", null)

        // Then
        assertEquals(ComicBookBarcodeError.NON_NUMERIC, assertIs<ComicBookBarcodeParseResult.Invalid>(result).error)
    }

    @Test
    fun testParseRejectsNonNumericAddOn() {
        // Given / When
        val result = ComicBookBarcode.parse(upc, "0011A")

        // Then
        assertEquals(ComicBookBarcodeError.NON_NUMERIC, assertIs<ComicBookBarcodeParseResult.Invalid>(result).error)
    }

    @Test
    fun testParseRejectsAddOnThatIsNeitherTwoNorFiveDigits() {
        // Given / When
        val result = ComicBookBarcode.parse(upc, "001")

        // Then
        assertEquals(ComicBookBarcodeError.INVALID_SUPPLEMENT, assertIs<ComicBookBarcodeParseResult.Invalid>(result).error)
    }

    @Test
    fun testParseIgnoresSpacesAndDashes() {
        // Given / When: as typed by hand from the printed digits
        val result = ComicBookBarcode.parse("7 59606-09558 2", " 00111 ")

        // Then
        assertEquals("75960609558200111", assertIs<ComicBookBarcodeParseResult.Valid>(result).barcode.fullBarcode)
    }

    @Test
    fun testBlankAddOnMeansNoAddOn() {
        // Given / When
        val result = ComicBookBarcode.parse(upc, "  ")

        // Then
        val barcode = assertIs<ComicBookBarcodeParseResult.Valid>(result).barcode
        assertNull(barcode.supplement)
        assertEquals(upc, barcode.fullBarcode)
    }

    @Test
    fun testBarcodeWithoutAddOnHasNoIssueHints() {
        // Given / When
        val barcode = assertIs<ComicBookBarcodeParseResult.Valid>(ComicBookBarcode.parse(upc)).barcode

        // Then: treated as Cover A, and asking for Cover A changes nothing
        assertNull(barcode.issueNumberHint)
        assertNull(barcode.coverVariant)
        assertNull(barcode.printing)
        assertTrue(barcode.isCoverA)
        assertEquals(barcode, barcode.asCoverA())
    }

    @Test
    fun testCoverAIsItsOwnCoverA() {
        // Given
        val coverA = ComicBookBarcode(upc, "00111")

        // When / Then
        assertEquals(coverA, coverA.asCoverA())
    }

    @Test
    fun testToStringSeparatesTheAddOn() {
        // When / Then: shown the way it's printed on the cover
        assertEquals("759606095582 00111", ComicBookBarcode(upc, "00111").toString())
        assertEquals(upc, ComicBookBarcode(upc, null).toString())
        assertEquals("$CONAN_UPC 02", ComicBookBarcode(CONAN_UPC, null, periodicalCode = "02").toString())
    }

    @Test
    fun testCheckDigitRequiresTwelveDigits() {
        // When / Then
        assertTrue(ComicBookBarcode.hasValidCheckDigit(upc))
        assertFalse(ComicBookBarcode.hasValidCheckDigit("75960609558"))
        assertFalse(ComicBookBarcode.hasValidCheckDigit("7596060955821"))
        assertFalse(ComicBookBarcode.hasValidCheckDigit("75960609558X"))
    }

    @Test
    fun testParseOrNullIsNullWithoutABarcode() {
        // When / Then: a copy may have none (FEAT-55)
        assertEquals(ComicBookBarcode(upc, "00111"), ComicBookBarcode.parseOrNull("${upc}00111"))
        assertNull(ComicBookBarcode.parseOrNull(null))
        assertNull(ComicBookBarcode.parseOrNull(""))
        assertNull(ComicBookBarcode.parseOrNull("12345"))
    }
}
