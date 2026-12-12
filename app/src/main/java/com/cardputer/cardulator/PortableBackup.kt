package com.cardputer.cardulator

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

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

    fun write(output: OutputStream, files: Map<String, File>) {
        require(files.keys.containsAll(listOf("state.json", "settings.json", "fonts/${FontLibrary.INDEX}")))
        require(files.size <= FontLibrary.MAX_FONTS + 3 && "manifest.txt" !in files)
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.txt")); zip.write(MANIFEST.toByteArray()); zip.closeEntry()
            var total = 0L
            for ((name, file) in files) {
                require(file.length() in 1..limit(name).toLong())
                total += file.length()
                require(total <= FontLibrary.MAX_TOTAL_BYTES + STATE_LIMIT + SETTINGS_LIMIT + 65536)
                zip.putNextEntry(ZipEntry(name))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    fun read(input: InputStream, destination: File): Map<String, File> {
        require(destination.isDirectory || destination.mkdirs())
        val files = linkedMapOf<String, File>()
        var total = 0L
        try {
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val maximum = limit(entry.name)
                    require(!entry.isDirectory && entry.name !in files && files.size < FontLibrary.MAX_FONTS + 4)
                    // Names are allowlisted above; no caller-controlled path components survive.
                    val file = File(destination, entry.name)
                    check(file.parentFile!!.isDirectory || file.parentFile!!.mkdirs())
                    var size = 0
                    file.outputStream().use { output ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val count = zip.read(buffer)
                            if (count < 0) break
                            size += count; total += count
                            require(size <= maximum && total <= FontLibrary.MAX_TOTAL_BYTES + STATE_LIMIT + SETTINGS_LIMIT + 65536 + 128)
                            output.write(buffer, 0, count)
                        }
                    }
                    require(size > 0)
                    files[entry.name] = file
                    zip.closeEntry()
                }
            }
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
