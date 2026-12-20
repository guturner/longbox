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
import com.guturner.longbox.domain.scanning.constants.ComicBookBarcodeFormat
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

/** The add-on half of the scan, as the overlay shows it. */
internal enum class AddOnStatus {
    /** Not confirmed yet: the hint above the window is red. */
    SEEKING,

    /** Confirmed: the hint turns green. */
    FOUND,

    /** None was ever seen within the grace period, so this is a book printed without one: the hint goes away. */
    ABSENT,
}

/** Where a scan stands after a frame: what the overlay draws, and the read to hand on once it completes. */
internal data class ScanProgress(
    val mainFound: Boolean = false,
    val addOn: AddOnStatus = AddOnStatus.SEEKING,
    /** Set only on the one frame where the scan completes. */
    val completed: ComicBarcodeRead? = null,
) {
    /** True when this frame turned either hint green, or put the add-on hint away; each of those buzzes once. */
    fun changedSince(previous: ScanProgress): Boolean = (mainFound && !previous.mainFound) || (addOn != previous.addOn && addOn != AddOnStatus.SEEKING)
}

/**
 * Guards against misreads (motion blur, partial occlusion, a neighbouring comic sliding into view) by
 * confirming each half of a comic barcode on its own (#92):
 *  - the main code must appear in [confirmFrames] consecutive reads, and
 *  - the add-on must read the same in [addOnConfirmFrames] of them. A misread add-on is simply outvoted, where
 *    it used to be locked in by being seen first.
 *
 * Only add-ons of [addOnLength] digits count: 5 for a direct-market comic, 2 for a 1970s-80s newsstand one, as the
 * scanner's format picker says (FIX-101). Only once both are confirmed is the scan complete. A book printed without
 * an add-on completes on the main code alone, but only if no add-on of that length was seen at all in the
 * [mainOnlyGraceMs] after the main code was confirmed: one partial sighting means it has an add-on, so the scan
 * keeps waiting for it rather than sending a 12-digit code that won't resolve.
 *
 * A completed scan is reported once. It isn't reported again until the barcode leaves view — a different code is
 * read, or nothing is read for [lostAfterMs] — so holding a comic still doesn't repeat it. Losing the barcode
 * part-way through starts over too.
 */
internal class ComicBarcodeConfirmer(
    val addOnLength: Int = ComicBookBarcodeFormat.DEFAULT.addOnLength,
    private val confirmFrames: Int = CONFIRM_FRAMES,
    private val addOnConfirmFrames: Int = ADD_ON_CONFIRM_FRAMES,
    private val mainOnlyGraceMs: Long = MAIN_ONLY_GRACE_MS,
    private val lostAfterMs: Long = LOST_AFTER_MS,
) {
    private var mainCode: String? = null
    private var mainCount = 0
    private var mainFoundAt: Long? = null
    private val addOnCounts = mutableMapOf<String, Int>()
    private var addOn: String? = null
    private var addOnAbsent = false
    private var completed = false
    private var lastSeen = 0L

    /** Feeds one frame: [read] is what the decoder found, or null when it found nothing. */
    fun onFrame(
        read: ComicBarcodeRead?,
        nowMillis: Long,
    ): ScanProgress {
        if (read == null) {
            if (mainCode != null && nowMillis - lastSeen > lostAfterMs) reset()
            return progress()
        }
        if (read.mainCode != mainCode) {
            // A different barcode: either the next comic or a misread — start over either way.
            reset()
            mainCode = read.mainCode
        }
        lastSeen = nowMillis
        if (completed) return progress()

        mainCount++
        read.addOn?.takeIf { it.length == addOnLength }?.let { seen ->
            val count = (addOnCounts[seen] ?: 0) + 1
            addOnCounts[seen] = count
            if (addOn == null && count >= addOnConfirmFrames) addOn = seen
        }
        if (mainFoundAt == null && mainCount >= confirmFrames) mainFoundAt = nowMillis

        val foundAt = mainFoundAt ?: return progress()
        if (addOn == null && addOnCounts.isEmpty() && nowMillis - foundAt > mainOnlyGraceMs) addOnAbsent = true
        if (addOn == null && !addOnAbsent) return progress()

        completed = true
        return progress(completed = ComicBarcodeRead(read.mainCode, addOn))
    }

    private fun progress(completed: ComicBarcodeRead? = null) = ScanProgress(
        mainFound = mainFoundAt != null,
        addOn = when {
            addOn != null -> AddOnStatus.FOUND
            addOnAbsent -> AddOnStatus.ABSENT
            else -> AddOnStatus.SEEKING
        },
        completed = completed,
    )

    private fun reset() {
        mainCode = null
        mainCount = 0
        mainFoundAt = null
        addOnCounts.clear()
        addOn = null
        addOnAbsent = false
        completed = false
    }

    companion object {
        /** Reads of the same main code needed to confirm it. Raised from 3 (#92): shuffling comics past the
         *  camera produced brief reads that were accepted before the right book was steady in view. */
        const val CONFIRM_FRAMES = 8

        /** Reads of the same add-on needed to confirm it. Lower than [CONFIRM_FRAMES] because the small add-on
         *  reads in fewer frames than the main code, and every one of its reads also needs the main code. */
        const val ADD_ON_CONFIRM_FRAMES = 4

        /** How long after the main code is confirmed to wait for any sign of an add-on before accepting the
         *  main code alone. */
        const val MAIN_ONLY_GRACE_MS = 2_500L

        /** How long with no reads before the barcode counts as gone. Frames that fail to decode are common
         *  even with a barcode steady in view, so this spans several of them. */
        const val LOST_AFTER_MS = 1_000L
    }
}
