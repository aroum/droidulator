package com.cardputer.cardulator

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException

internal class CalculatorFontSettings(private val context: Context) {
    data class Selection(
        val typeface: Typeface, val name: String?, val id: String = FontLibrary.DEFAULT,
        val entries: List<FontLibrary.Entry> = emptyList()
    )

    private val preferences = context.getSharedPreferences("droidulator_prefs", Context.MODE_PRIVATE)
    internal val directory = File(context.filesDir, "fonts")
    internal val library = FontLibrary(directory) { decode(it) }

    private fun decode(file: File): Typeface = if (android.os.Build.VERSION.SDK_INT >= 26) {
        requireNotNull(Typeface.Builder(file).build()) { "Invalid font" }
    } else Typeface.createFromFile(file)

    private fun migrateLegacy() {
        if (File(directory, FontLibrary.INDEX).exists()) return
        val legacy = AtomicFile(File(context.filesDir, "custom_font.sfnt"))
        val file = try { legacy.openRead().close(); File(context.filesDir, "custom_font.sfnt") }
        catch (_: FileNotFoundException) { return }
        library.add(listOf(file to (preferences.getString("custom_font_name", null) ?: "Custom font")))
        legacy.delete()
        preferences.edit().remove("custom_font_name").apply()
    }

    private fun selection(state: FontLibrary.State): Selection {
        val entries = state.entries.map { entry ->
            val name = FontFileFormat.displayName(library.file(entry.id))
            if (name == null) entry else entry.copy(name = name)
        }
        val entry = entries.firstOrNull { it.id == state.active }
        return Selection(if (entry == null) Typeface.MONOSPACE else decode(library.file(entry.id)),
            entry?.name, state.active, entries)
    }

    fun restore(): Selection {
        return try {
            migrateLegacy()
            val state = library.state()
            runCatching { selection(state) }.getOrElse {
                Selection(Typeface.MONOSPACE, null, entries = state.entries)
            }
        } catch (_: Exception) { Selection(Typeface.MONOSPACE, null) }
    }

    fun importFonts(uris: List<Uri>): Selection {
        require(uris.isNotEmpty() && uris.size <= FontLibrary.MAX_FONTS)
        migrateLegacy()
        val temporary = mutableListOf<File>()
        var stagedBytes = 0L
        try {
            val sources = uris.map { uri ->
                val candidate = File.createTempFile("font-import-", ".sfnt", context.cacheDir)
                temporary += candidate
                val input = context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException()
                input.use { source ->
                    candidate.outputStream().use { output ->
                        val buffer = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val count = source.read(buffer)
                            if (count < 0) break
                            total += count
                            stagedBytes += count
                            require(stagedBytes <= FontLibrary.MAX_TOTAL_BYTES) { "Font collection exceeds 256 MiB" }
                            require(total <= FontFileFormat.MAX_BYTES) { "Font exceeds 16 MiB" }
                            output.write(buffer, 0, count)
                        }
                    }
                }
                val name = runCatching {
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    }
                }.getOrNull() ?: "Custom font"
                candidate to name
            }
            return selection(library.add(sources))
        } finally { temporary.forEach(File::delete) }
    }

    fun select(id: String): Selection {
        migrateLegacy()
        // Decode before publishing the new selection, leaving the current font intact on failure.
        val next = selection(library.state().copy(active = id))
        library.select(id)
        return next
    }

    fun remove(id: String): Selection = selection(library.remove(id))

    fun validateBackup(fontsDirectory: File): FontLibrary.State {
        val state = FontLibrary.readManifest(File(fontsDirectory, FontLibrary.INDEX))
        for (entry in state.entries) {
            val font = File(fontsDirectory, "${entry.id}.sfnt")
            FontFileFormat.validate(font)
            require(FontLibrary.digest(font) == entry.id)
            decode(font)
        }
        val installed = library.state().entries
        val merged = (installed + state.entries).distinctBy { it.id }
        require(merged.size <= FontLibrary.MAX_FONTS)
        val importedIds = state.entries.map { it.id }.toSet()
        require(merged.sumOf {
            if (it.id in importedIds) File(fontsDirectory, "${it.id}.sfnt").length()
            else library.file(it.id).length()
        } <= FontLibrary.MAX_TOTAL_BYTES)
        return state
    }

    fun importBackup(fontsDirectory: File): Selection =
        selection(library.restore(File(fontsDirectory, FontLibrary.INDEX), fontsDirectory))
}
