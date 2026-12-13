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

    /** Prefer the full display name so different styles of a family stay distinguishable. */
    fun displayName(file: File): String? = runCatching {
        RandomAccessFile(file, "r").use { input ->
            input.seek(4)
            val tables = input.readUnsignedShort()
            for (index in 0 until tables) {
                input.seek(12L + index * 16L)
                if (input.readInt() != 0x6E616D65) continue // name
                input.skipBytes(4)
                val offset = input.readInt().toLong() and 0xffffffffL
                val length = input.readInt().toLong() and 0xffffffffL
                if (length < 6 || offset + length > input.length()) return null
                return readDisplayName(input, offset, length)
            }
            null
        }
    }.getOrNull()

    private fun readDisplayName(input: RandomAccessFile, offset: Long, length: Long): String? {
        input.seek(offset)
        if (input.readUnsignedShort() !in 0..1) return null
        val count = input.readUnsignedShort()
        val storage = input.readUnsignedShort()
        if (6L + count * 12L > storage || storage > length) return null

        var best: String? = null
        var bestPriority = 0
        for (index in 0 until count) {
            input.seek(offset + 6L + index * 12L)
            val platform = input.readUnsignedShort()
            val encoding = input.readUnsignedShort()
            val language = input.readUnsignedShort()
            val name = input.readUnsignedShort()
            val size = input.readUnsignedShort()
            val start = storage + input.readUnsignedShort()
            val namePriority = when (name) {
                4 -> 3
                16 -> 2
                1 -> 1
                else -> continue
            }
            val unicode = platform == 0 || (platform == 3 && (encoding == 0 || encoding == 1 || encoding == 10))
            val charset = when {
                unicode && size % 2 == 0 -> Charsets.UTF_16BE
                platform == 1 && encoding == 0 ->
                    runCatching { charset("x-MacRoman") }.getOrNull() ?: continue
                else -> continue
            }
            val english = (platform == 3 && (language and 0x3ff) == 9) ||
                (platform == 1 && language == 0)
            val priority = namePriority * 4 + (if (english) 2 else 0) + (if (unicode) 1 else 0)
            if (priority <= bestPriority || size !in 1..1024 || start + size > length) continue
            input.seek(offset + start)
            val bytes = ByteArray(size)
            input.readFully(bytes)
            val label = bytes.toString(charset).filterNot { it.isISOControl() }.trim().take(120)
            if (label.isNotEmpty() && '\uFFFD' !in label) {
                best = label
                bestPriority = priority
            }
        }
        return best
    }
}
