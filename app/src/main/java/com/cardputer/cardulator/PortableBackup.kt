package com.cardputer.cardulator

import io.github.aroum.android.common.BackupArchive
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/** A bounded, versioned archive; never extracts arbitrary archive paths. */
internal object PortableBackup {
    const val STATE_LIMIT = 32 * 1024 * 1024
    const val SETTINGS_LIMIT = 1024 * 1024
    private const val MANIFEST = "droidulator-backup-v1"
    private val FONT_PATH = Regex("fonts/[a-f0-9]{64}\\.sfnt")

    private fun limit(name: String): Int = when {
        name == "manifest.txt" -> 128
        name == "state.json" -> STATE_LIMIT
        name == "settings.json" -> SETTINGS_LIMIT
        name == "fonts/${FontLibrary.INDEX}" -> 65536
        FONT_PATH.matches(name) -> FontFileFormat.MAX_BYTES
        else -> throw IllegalArgumentException("Unsupported archive entry")
    }

    private val payloadLimit = FontLibrary.MAX_TOTAL_BYTES + STATE_LIMIT + SETTINGS_LIMIT + 65536
    private val limits = BackupArchive.Limits(FontLibrary.MAX_FONTS + 4, payloadLimit + 128) { name ->
        limit(name).toLong()
    }

    fun write(output: OutputStream, files: Map<String, File>) {
        require(files.keys.containsAll(listOf("state.json", "settings.json", "fonts/${FontLibrary.INDEX}")))
        require(files.size <= FontLibrary.MAX_FONTS + 3 && "manifest.txt" !in files)
        BackupArchive.write(output, limits) { writer ->
            writer.write("manifest.txt", MANIFEST.byteInputStream())
            var total = 0L
            for ((name, file) in files) {
                val size = file.length()
                require(size in 1..limit(name).toLong())
                total += size
                require(total <= payloadLimit)
                file.inputStream().use { writer.write(name, it) }
            }
        }
    }

    fun read(input: InputStream, destination: File): Map<String, File> {
        require(destination.isDirectory || destination.mkdirs())
        try {
            val files = BackupArchive.stageFiles(input, limits, destination, false)
            require(files.keys.containsAll(listOf("manifest.txt", "state.json", "settings.json", "fonts/${FontLibrary.INDEX}")))
            require(files.getValue("manifest.txt").readText() == MANIFEST) { "Unsupported backup version" }
            val catalogue = FontLibrary.readManifest(files.getValue("fonts/${FontLibrary.INDEX}"))
            val expected = catalogue.entries.map { "fonts/${it.id}.sfnt" }.toSet()
            require(files.keys.filter { FONT_PATH.matches(it) }.toSet() == expected) { "Incomplete font collection" }
            return files
        } catch (failure: Exception) {
            destination.deleteRecursively()
            throw failure
        }
    }
}
