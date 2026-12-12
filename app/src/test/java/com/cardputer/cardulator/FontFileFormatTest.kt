package com.cardputer.cardulator

import java.io.File
import java.io.RandomAccessFile
import org.junit.Assert.fail
import org.junit.Test

class FontFileFormatTest {
    private fun font(signature: Int = 0x00010000, test: (File) -> Unit) {
        val file = File.createTempFile("font-test-", ".sfnt")
        try {
            RandomAccessFile(file, "rw").use {
                it.writeInt(signature)
                it.writeShort(1)
                it.write(ByteArray(6))
                it.writeInt(0x68656164) // head
                it.writeInt(0)
                it.writeInt(28)
                it.writeInt(4)
                it.writeInt(0)
            }
            test(file)
        } finally {
            file.delete()
        }
    }

    private fun rejects(file: File) {
        try { FontFileFormat.validate(file); fail("Invalid font accepted") }
        catch (_: IllegalArgumentException) { }
    }

    @Test fun acceptsTtfAndOtfContainers() {
        for (signature in listOf(0x00010000, 0x4F54544F, 0x74727565)) font(signature) {
            FontFileFormat.validate(it)
        }
    }

    @Test fun rejectsOtherFileTypes() {
        font(0x504B0304) { rejects(it) }
    }

    @Test fun rejectsTruncatedDirectoryAndTable() {
        for (length in listOf(0L, 11L, 20L, 30L)) font { file ->
            RandomAccessFile(file, "rw").use { it.setLength(length) }
            rejects(file)
        }
    }

    @Test fun rejectsOversizedFileAndUnsignedOffsetOutsideFile() {
        font { file ->
            RandomAccessFile(file, "rw").use { it.setLength(FontFileFormat.MAX_BYTES.toLong() + 1) }
            rejects(file)
        }
        font { file ->
            RandomAccessFile(file, "rw").use { it.seek(20); it.writeInt(-1) }
            rejects(file)
        }
    }
}
