package com.guturner.longbox.android

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.Result
import com.google.zxing.ResultMetadataType
import com.google.zxing.common.HybridBinarizer
import kotlin.math.abs
import kotlin.math.max

/** One barcode as read: the UPC-A/EAN-13 main code, and the add-on if one was read with it. */
internal data class ComicBarcodeRead(
    val mainCode: String,
    val addOn: String?,
)

/**
 * Decodes one greyscale frame. Kept free of CameraX so the same path can be fed photos in tests.
 * Not thread-safe: the reader is reused across frames, as the camera's single analysis thread does.
 */
internal class ComicBarcodeDecoder {

    private val reader = MultiFormatReader().apply {
        setHints(
            mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.UPC_A, BarcodeFormat.EAN_13),
                DecodeHintType.TRY_HARDER to true,
            ),
        )
    }

    /** [luma] is one byte of brightness per pixel, row by row. Returns null when no barcode is found. */
    fun decode(
        luma: ByteArray,
        width: Int,
        height: Int,
    ): ComicBarcodeRead? {
        val result = decode(PlanarYUVLuminanceSource(luma, width, height, 0, 0, width, height, false)) ?: return null
        val addOn = result.addOn() ?: findAddOnNear(result, luma, width, height)
        return ComicBarcodeRead(result.text, addOn)
    }

    /**
     * ZXing reads one horizontal line at a time and stops at the first line where the main code decodes.
     * On a comic the add-on's digits are printed above its bars, so its bars are shorter than the main
     * ones; if that first line passes above them, the add-on is never seen. Re-read single lines above and
     * below the one that worked, spaced by the barcode's own size, until one also crosses the add-on.
     */
    private fun findAddOnNear(
        result: Result,
        luma: ByteArray,
        width: Int,
        height: Int,
    ): String? {
        val points = result.resultPoints?.filterNotNull().orEmpty()
        if (points.size < 2) return null
        val row = points.map { it.y }.average().toInt()
        val barcodeWidth = abs(points.last().x - points.first().x)
        val step = max(1, (barcodeWidth / ADD_ON_SEARCH_STEPS_PER_WIDTH).toInt())

        for (n in 1..ADD_ON_SEARCH_STEPS_EACH_WAY) {
            for (y in intArrayOf(row + n * step, row - n * step)) {
                if (y !in 0 until height) continue
                val line = decode(PlanarYUVLuminanceSource(luma, width, height, 0, y, width, 1, false)) ?: continue
                if (line.text == result.text) line.addOn()?.let { return it }
            }
        }
        return null
    }

    private fun decode(source: PlanarYUVLuminanceSource): Result? = try {
        reader.decodeWithState(BinaryBitmap(HybridBinarizer(source)))
    } catch (_: NotFoundException) {
        null
    } finally {
        reader.reset()
    }

    private fun Result.addOn(): String? = resultMetadata?.get(ResultMetadataType.UPC_EAN_EXTENSION) as? String

    companion object {
        /** Search lines are 1/50 of the barcode's width apart… */
        private const val ADD_ON_SEARCH_STEPS_PER_WIDTH = 50

        /** …up to half its width above and below, which covers a barcode's full height. */
        private const val ADD_ON_SEARCH_STEPS_EACH_WAY = 25

        /**
         * Rotates a greyscale frame 90° clockwise, returning (pixels, newWidth, newHeight). Barcodes held
         * level in portrait arrive sideways from the sensor; 1D symbols decode in either direction, so one
         * rotation direction serves both 90° and 270°.
         */
        fun rotate90(
            luma: ByteArray,
            width: Int,
            height: Int,
        ): Triple<ByteArray, Int, Int> {
            val rotated = ByteArray(luma.size)
            for (y in 0 until height) for (x in 0 until width) rotated[x * height + (height - 1 - y)] = luma[y * width + x]
            return Triple(rotated, height, width)
        }
    }
}

/**
 * Guards against transient misreads (motion blur, partial occlusion): the same main code must appear
 * in [confirmFrames] consecutive frames before it is accepted. The add-on is captured from any frame
 * in that window; if [mainOnlyGraceMs] passes without one, the main code is accepted alone so
 * pre-1990s books still scan.
 *
 * After accepting a code it starts over, so a barcode held in view keeps being reported every
 * [confirmFrames] frames; de-duplicating those is the scan screen's job.
 */
internal class ComicBarcodeConfirmer(
    private val confirmFrames: Int = CONFIRM_FRAMES,
    private val mainOnlyGraceMs: Long = MAIN_ONLY_GRACE_MS,
) {
    private var pendingMain: String? = null
    private var pendingAddOn: String? = null
    private var mainCount: Int = 0
    private var mainFirstSeen: Long = 0L

    /** Feeds one decoded frame; returns the accepted read once it is confirmed, otherwise null. */
    fun onFrame(
        mainCode: String,
        addOn: String?,
        nowMillis: Long,
    ): ComicBarcodeRead? {
        if (mainCode != pendingMain) {
            // New barcode seen — reset confirmation window.
            pendingMain = mainCode
            pendingAddOn = addOn?.takeIf { it.length == 5 }
            mainCount = 1
            mainFirstSeen = nowMillis
        } else {
            mainCount++
            // Grab add-on the first time we see it in this window.
            if (pendingAddOn == null && addOn?.length == 5) pendingAddOn = addOn
        }

        val confirmed = mainCount >= confirmFrames
        val addOnSettled = pendingAddOn != null || (nowMillis - mainFirstSeen > mainOnlyGraceMs)
        if (!confirmed || !addOnSettled) return null

        val read = ComicBarcodeRead(mainCode, pendingAddOn)
        pendingMain = null
        pendingAddOn = null
        mainCount = 0
        return read
    }

    companion object {
        /** Frames the same main code must appear in before the result is emitted. */
        const val CONFIRM_FRAMES = 3

        /** How long to wait for the EAN-5 add-on before accepting the main code alone.
         *  The add-on symbol is physically smaller and often clips at the edge of the frame;
         *  2.5 s gives the camera more chances to capture it without frustrating the user. */
        const val MAIN_ONLY_GRACE_MS = 2_500L
    }
}
