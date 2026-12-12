package com.cardputer.cardulator

import java.io.File
import java.io.RandomAccessFile

/** Check the SFNT container before asking Android to decode the font. */
internal object FontFileFormat {
    const val MAX_BYTES = 16 * 1024 * 1024

    fun validate(file: File) {
        require(file.length() in 12..MAX_BYTES.toLong()) { "Invalid font size" }
        RandomAccessFile(file, "r").use { input ->
            val signature = input.readInt()
            require(signature == 0x00010000 || signature == 0x4F54544F || signature == 0x74727565) {
                "Choose a TTF or OTF font"
            }
            val tables = input.readUnsignedShort()
            require(tables > 0 && 12L + tables * 16L <= input.length()) { "Incomplete font directory" }
            input.seek(12)
            repeat(tables) {
                input.skipBytes(8) // Tag and checksum.
                val offset = input.readInt().toLong() and 0xffffffffL
                val length = input.readInt().toLong() and 0xffffffffL
                require(offset <= input.length() && length <= input.length() - offset) {
                    "Incomplete font table"
                }
            }
        }
    }
}
