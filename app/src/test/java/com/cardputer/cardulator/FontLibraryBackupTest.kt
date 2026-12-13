package com.cardputer.cardulator

import io.github.aroum.android.common.FileDigests
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class FontLibraryBackupTest {
    private fun fixture(test: (File) -> Unit) {
        val directory = File.createTempFile("font-library-", ".dir")
        directory.delete(); check(directory.mkdir())
        try { test(directory) } finally { directory.deleteRecursively() }
    }
    private fun font(root: File, name: String, value: Int): File = File(root, name).also { file ->
        RandomAccessFile(file, "rw").use {
            it.writeInt(0x00010000); it.writeShort(1); it.write(ByteArray(6))
            it.writeInt(0x68656164); it.writeInt(0); it.writeInt(28); it.writeInt(4); it.writeInt(value)
        }
    }
    private fun library(root: File) = FontLibrary(File(root, "library")) { }
    private fun rejected(work: () -> Unit) {
        try { work(); fail("Invalid input accepted") } catch (_: IllegalArgumentException) { }
    }

    @Test fun multipleFontsSelectionDeduplicationAndDeletionPersist() = fixture { root ->
        val library = library(root)
        val first = font(root, "first.ttf", 1)
        val second = font(root, "second.ttf", 2)
        val state = library.add(listOf(first to "First", second to "Second"))
        assertEquals(2, state.entries.size)
        assertEquals(FileDigests.sha256(second), state.active)
        val duplicate = library.add(listOf(first to "Duplicate name"))
        assertEquals(2, duplicate.entries.size)
        assertEquals("First", duplicate.entries.first().name)
        library.select(FontLibrary.DEFAULT)
        assertEquals(2, library(root).state().entries.size)
        library.select(duplicate.active)
        assertEquals(FontLibrary.DEFAULT, library.remove(duplicate.active).active)
        assertEquals(1, library.state().entries.size)
    }

    @Test fun invalidBatchKeepsPreviousLibraryAndSelection() = fixture { root ->
        val library = library(root)
        val original = library.add(listOf(font(root, "original.ttf", 1) to "Original"))
        val invalid = File(root, "bad.ttf").apply { writeText("not a font") }
        rejected { library.add(listOf(font(root, "valid.ttf", 2) to "Valid", invalid to "Invalid")) }
        assertEquals(original, library.state())
    }

    @Test fun archiveRoundTripPreservesFontBytesNamesAndActiveSelection() = fixture { root ->
        val library = library(root)
        val source = font(root, "nerd.ttf", 123)
        val original = library.add(listOf(source to "Nerd Font \uf07c"))
        val manifest = File(root, "manifest.properties")
        FontLibrary.writeManifest(manifest, original)
        val state = File(root, "state.json").apply { writeText("{}") }
        val settings = File(root, "settings.json").apply { writeText("{}") }
        val output = ByteArrayOutputStream()
        PortableBackup.write(output, mapOf("state.json" to state, "settings.json" to settings,
            "fonts/${FontLibrary.INDEX}" to manifest, "fonts/${original.active}.sfnt" to source))
        val unpacked = File(root, "unpacked")
        PortableBackup.read(ByteArrayInputStream(output.toByteArray()), unpacked)
        val restored = FontLibrary(File(root, "other-library")) { }
        val result = restored.restore(File(unpacked, "fonts/${FontLibrary.INDEX}"), File(unpacked, "fonts"))
        assertEquals(original, result)
        assertArrayEquals(source.readBytes(), restored.file(result.active).readBytes())
    }

    @Test fun tamperedFontDoesNotChangeExistingLibrary() = fixture { root ->
        val library = library(root)
        val original = library.add(listOf(font(root, "first.ttf", 1) to "First"))
        val staged = File(root, "staged").apply { mkdir() }
        val expected = FileDigests.sha256(font(root, "second.ttf", 2))
        font(staged, "$expected.sfnt", 999)
        val manifest = File(staged, FontLibrary.INDEX)
        FontLibrary.writeManifest(manifest, FontLibrary.State(expected, listOf(FontLibrary.Entry(expected, "Second"))))
        rejected { library.restore(manifest, staged) }
        assertEquals(original, library.state())
    }

    @Test fun archiveRejectsTraversalUnknownEntriesAndOversizedSettings() = fixture { root ->
        for ((index, name) in listOf("../escape", "unknown.json", "settings.json").withIndex()) {
            val bytes = ByteArrayOutputStream()
            ZipOutputStream(bytes).use {
                it.putNextEntry(ZipEntry(name))
                it.write(if (name == "settings.json") ByteArray(PortableBackup.SETTINGS_LIMIT + 1) else byteArrayOf(1))
                it.closeEntry()
            }
            rejected { PortableBackup.read(ByteArrayInputStream(bytes.toByteArray()), File(root, "out$index")) }
        }
        assertFalse(File(root, "escape").exists())
    }

    @Test fun missingFontFileInArchiveIsRejected() = fixture { root ->
        val source = font(root, "font.ttf", 1)
        val id = FileDigests.sha256(source)
        val manifest = File(root, "manifest.properties")
        FontLibrary.writeManifest(manifest, FontLibrary.State(id, listOf(FontLibrary.Entry(id, "Font"))))
        val json = File(root, "data.json").apply { writeText("{}") }
        val output = ByteArrayOutputStream()
        PortableBackup.write(output, mapOf("state.json" to json, "settings.json" to json, "fonts/${FontLibrary.INDEX}" to manifest))
        rejected { PortableBackup.read(ByteArrayInputStream(output.toByteArray()), File(root, "out")) }
    }
}
