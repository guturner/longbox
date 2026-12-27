package com.guturner.longbox.data.debugging.entities

/**
 * A .zip file without compression, written the same way on every platform, since Kotlin has no zip writer for the web
 * (#155). Each file is held as it is ("stored"), which every zip tool reads.
 */
internal object StoredZip {
    private const val LOCAL_HEADER = 0x04034b50
    private const val CENTRAL_HEADER = 0x02014b50
    private const val END_OF_DIRECTORY = 0x06054b50
    private const val VERSION = 20

    /** Bit 11: names are UTF-8. */
    private const val UTF8_NAMES = 0x0800

    /** 1980-01-01, the earliest a zip can say: the real times are in the files. */
    private const val DOS_DATE = 0x0021

    private val crcTable = IntArray(256) { index ->
        var value = index
        repeat(8) { value = if (value and 1 != 0) (value ushr 1) xor 0xEDB88320.toInt() else value ushr 1 }
        value
    }

    /** [files] by name, in order. */
    fun of(files: Map<String, ByteArray>): ByteArray {
        val contents = ByteWriter()
        val directory = ByteWriter()
        files.forEach { (name, bytes) ->
            val offset = contents.size
            val encodedName = name.encodeToByteArray()
            contents.int(LOCAL_HEADER)
            contents.commonHeader(encodedName, bytes)
            contents.bytes(encodedName)
            contents.bytes(bytes)

            directory.int(CENTRAL_HEADER)
            directory.short(VERSION)
            directory.commonHeader(encodedName, bytes)
            directory.short(0) // comment length
            directory.short(0) // disk
            directory.short(0) // internal attributes
            directory.int(0) // external attributes
            directory.int(offset)
            directory.bytes(encodedName)
        }
        val directoryOffset = contents.size
        val directorySize = directory.size
        contents.bytes(directory.toByteArray())
        contents.int(END_OF_DIRECTORY)
        contents.short(0) // this disk
        contents.short(0) // the directory's disk
        contents.short(files.size)
        contents.short(files.size)
        contents.int(directorySize)
        contents.int(directoryOffset)
        contents.short(0) // comment length
        return contents.toByteArray()
    }

    /** What a file's own header and its directory entry both say, in the same order. */
    private fun ByteWriter.commonHeader(
        name: ByteArray,
        bytes: ByteArray,
    ) {
        short(VERSION)
        short(UTF8_NAMES)
        short(0) // stored
        short(0) // time
        short(DOS_DATE)
        int(crc32(bytes))
        int(bytes.size)
        int(bytes.size)
        short(name.size)
        short(0) // extra field length
    }

    private fun crc32(bytes: ByteArray): Int {
        var crc = -1
        for (byte in bytes) crc = (crc ushr 8) xor crcTable[(crc xor byte.toInt()) and 0xFF]
        return crc.inv()
    }

    /** Bytes in a zip's little-endian order, joined once at the end. */
    private class ByteWriter {
        private val parts = mutableListOf<ByteArray>()
        var size = 0
            private set

        fun bytes(value: ByteArray) {
            parts += value
            size += value.size
        }

        fun short(value: Int) = bytes(byteArrayOf(value.toByte(), (value shr 8).toByte()))

        fun int(value: Int) = bytes(ByteArray(4) { (value shr (8 * it)).toByte() })

        fun toByteArray(): ByteArray {
            val all = ByteArray(size)
            var at = 0
            parts.forEach {
                it.copyInto(all, at)
                at += it.size
            }
            return all
        }
    }
}
