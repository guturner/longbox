package com.guturner.longbox.desktop

import com.guturner.longbox.ui.QrLabelOutputKind
import com.guturner.longbox.ui.QrLabelOutputResult
import java.awt.Color
import java.awt.image.BufferedImage
import java.awt.print.PageFormat
import java.awt.print.Pageable
import java.awt.print.Paper
import java.awt.print.Printable
import java.awt.print.PrinterException
import java.awt.print.PrinterJob
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame

/** Printing a box's label (FIX-79): the user's choice in the print dialog, and what lands on the page. */
class QrLabelPrinterTest {
    /** A printer job that answers the print dialog as told and keeps what it was given, instead of printing. */
    private class FakePrinterJob(
        private val chosen: Boolean,
        private val fails: Boolean = false,
    ) : PrinterJob() {
        var painter: Printable? = null
        var printed = false
        private var name = ""

        override fun setPrintable(painter: Printable) {
            this.painter = painter
        }
        override fun setPrintable(
            painter: Printable,
            format: PageFormat,
        ) {
            this.painter = painter
        }
        override fun setPageable(document: Pageable) = Unit
        override fun printDialog() = chosen
        override fun pageDialog(page: PageFormat) = page
        override fun defaultPage(page: PageFormat) = page
        override fun validatePage(page: PageFormat) = page
        override fun print() {
            if (fails) throw PrinterException("out of paper")
            printed = true
        }
        override fun setCopies(copies: Int) = Unit
        override fun getCopies() = 1
        override fun getUserName() = "test"
        override fun setJobName(jobName: String) {
            name = jobName
        }
        override fun getJobName() = name
        override fun cancel() = Unit
        override fun isCancelled() = false
    }

    private val label = BufferedImage(300, 300, BufferedImage.TYPE_INT_RGB).apply {
        createGraphics().apply {
            color = Color.BLACK
            fillRect(0, 0, 300, 300)
            dispose()
        }
    }

    @Test
    fun testTheLabelIsPrintedOnThePrinterTheUserPicks() {
        // Given
        val job = FakePrinterJob(chosen = true)

        // When
        val result = QrLabelPrinter.print(job, label, "longbox-label-1-1-court-of-owls.png")

        // Then
        assertEquals(QrLabelOutputResult.DONE, result)
        assertEquals("longbox-label-1-1-court-of-owls", job.jobName)
        assertNotNull(job.painter)
        assertEquals(true, job.printed)
        assertSame(QrLabelOutputKind.PRINT, QrLabelPrinter.kind)
    }

    @Test
    fun testClosingThePrintDialogPrintsNothing() {
        val job = FakePrinterJob(chosen = false)

        assertEquals(QrLabelOutputResult.CANCELLED, QrLabelPrinter.print(job, label, "label.png"))
        assertEquals(false, job.printed)
    }

    @Test
    fun testAPrinterThatFailsIsReported() {
        assertEquals(QrLabelOutputResult.FAILED, QrLabelPrinter.print(FakePrinterJob(chosen = true, fails = true), label, "label.png"))
    }

    @Test
    fun testTheLabelIsTwoInchesSquareInTheTopLeftOfThePrintableAreaOnOnePage() {
        // Given: a letter page with half-inch margins
        val format = PageFormat().apply {
            paper = Paper().apply {
                setSize(612.0, 792.0)
                setImageableArea(36.0, 36.0, 540.0, 720.0)
            }
        }
        val page = BufferedImage(612, 792, BufferedImage.TYPE_INT_RGB).apply {
            createGraphics().apply {
                color = Color.WHITE
                fillRect(0, 0, 612, 792)
                dispose()
            }
        }
        val printable = QrLabelPrinter.LabelPrintable(label)

        // When
        val first = printable.print(page.createGraphics(), format, 0)
        val second = printable.print(page.createGraphics(), format, 1)

        // Then: black from (36,36) to just short of (180,180), and nothing past it
        assertEquals(Printable.PAGE_EXISTS, first)
        assertEquals(Printable.NO_SUCH_PAGE, second)
        assertEquals(Color.BLACK.rgb, page.getRGB(40, 40))
        assertEquals(Color.BLACK.rgb, page.getRGB(176, 176))
        assertEquals(Color.WHITE.rgb, page.getRGB(30, 30))
        assertEquals(Color.WHITE.rgb, page.getRGB(184, 184))
    }

    @Test
    fun testOnASmallLabelPageTheLabelShrinksToFit() {
        // Given: a one-inch label roll
        val format = PageFormat().apply {
            paper = Paper().apply {
                setSize(72.0, 72.0)
                setImageableArea(0.0, 0.0, 72.0, 72.0)
            }
        }
        val page = BufferedImage(144, 144, BufferedImage.TYPE_INT_RGB).apply {
            createGraphics().apply {
                color = Color.WHITE
                fillRect(0, 0, 144, 144)
                dispose()
            }
        }

        // When
        QrLabelPrinter.LabelPrintable(label).print(page.createGraphics(), format, 0)

        // Then
        assertEquals(Color.BLACK.rgb, page.getRGB(70, 70))
        assertEquals(Color.WHITE.rgb, page.getRGB(74, 74))
    }
}
