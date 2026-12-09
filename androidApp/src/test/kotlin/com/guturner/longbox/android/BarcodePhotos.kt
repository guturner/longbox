package com.guturner.longbox.android

import java.io.File

/** The barcode photos in src/test/resources/barcodes/, read the way the camera sees them. */
internal object BarcodePhotos {

    /** The photo called [name] in src/test/resources/barcodes/. */
    fun file(name: String): File = File(checkNotNull(javaClass.classLoader?.getResource("barcodes/$name")) { "No barcode photo $name" }.toURI())

    /** Decodes [frame] as saved, then turned: the same rotation the analyzer applies to sideways frames. */
    fun decode(
        decoder: ComicBarcodeDecoder,
        frame: Triple<ByteArray, Int, Int>,
    ): ComicBarcodeRead? = decoder.decode(frame.first, frame.second, frame.third)
        ?: ComicBarcodeDecoder.rotate90(frame.first, frame.second, frame.third).let { decoder.decode(it.first, it.second, it.third) }

    /**
     * Reads a JPG/PNG as one brightness byte per pixel, like the camera's Y plane. Unit tests run on the
     * desktop JVM, which has javax.imageio, but compile against android.jar, which doesn't — so it's
     * reached by reflection rather than imported.
     */
    fun readLuma(photo: File): Triple<ByteArray, Int, Int>? {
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
}
