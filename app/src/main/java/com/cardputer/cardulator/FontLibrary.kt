package com.cardputer.cardulator

import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Properties

/** Content-addressed fonts with an atomically replaced, portable catalogue. */
internal class FontLibrary(private val directory: File, private val validateFont: (File) -> Unit) {
    data class Entry(val id: String, val name: String)
    data class State(val active: String = DEFAULT, val entries: List<Entry> = emptyList())

    fun file(id: String): File {
        require(ID.matches(id))
        return File(directory, "$id.sfnt")
    }

    fun state(): State = File(directory, INDEX).takeIf(File::exists)?.let(::readManifest) ?: State()

    fun select(id: String): State {
        val state = state()
        require(id == DEFAULT || state.entries.any { it.id == id })
        if (id != DEFAULT) checkFont(file(id))
        return state.copy(active = id).also(::save)
    }

    fun remove(id: String): State {
        val old = state()
        require(old.entries.any { it.id == id })
        val next = State(if (old.active == id) DEFAULT else old.active, old.entries.filterNot { it.id == id })
        save(next)
        file(id).delete()
        return next
    }

    fun add(sources: List<Pair<File, String>>): State {
        require(sources.isNotEmpty() && sources.size <= MAX_FONTS)
        val old = state()
        val entries = old.entries.toMutableList()
        val files = linkedMapOf<String, File>()
        var active = old.active
        for ((source, name) in sources) {
            checkFont(source)
            val id = digest(source)
            if (entries.none { it.id == id }) entries += Entry(id, cleanName(FontFileFormat.displayName(source) ?: name))
            files[id] = source
            active = id
        }
        return install(State(active, entries), files)
    }

    fun restore(manifest: File, fontsDirectory: File): State {
        val imported = readManifest(manifest)
        val old = state()
        val entries = old.entries.associateByTo(linkedMapOf()) { it.id }
        val files = linkedMapOf<String, File>()
        for (entry in imported.entries) {
            val source = File(fontsDirectory, "${entry.id}.sfnt")
            checkFont(source)
            require(digest(source) == entry.id) { "Font checksum mismatch" }
            entries.putIfAbsent(entry.id, entry)
            files[entry.id] = source
        }
        return install(State(imported.active, entries.values.toList()), files)
    }

    fun save(state: State) {
        validateState(state)
        check(directory.isDirectory || directory.mkdirs())
        val temporary = File.createTempFile("catalogue-", ".tmp", directory)
        try {
            writeManifest(temporary, state)
            check(temporary.renameTo(File(directory, INDEX))) { "Cannot save font catalogue" }
        } finally { temporary.delete() }
    }

    private fun checkFont(file: File) {
        FontFileFormat.validate(file)
        validateFont(file)
    }

    private fun install(state: State, sources: Map<String, File>): State {
        validateState(state)
        check(directory.isDirectory || directory.mkdirs())
        val created = mutableListOf<File>()
        try {
            for ((id, source) in sources) {
                val target = file(id)
                if (target.exists()) {
                    require(digest(target) == id) { "Damaged installed font" }
                    continue
                }
                val temporary = File.createTempFile("install-", ".tmp", directory)
                try {
                    source.inputStream().use { input ->
                        FileOutputStream(temporary).use { output -> input.copyTo(output); output.fd.sync() }
                    }
                    check(temporary.renameTo(target))
                    created += target
                } finally { temporary.delete() }
            }
            require(state.entries.sumOf { file(it.id).length() } <= MAX_TOTAL_BYTES)
            save(state)
            return state
        } catch (failure: Exception) {
            created.forEach(File::delete)
            throw failure
        }
    }

    companion object {
        const val DEFAULT = "default"
        const val INDEX = "manifest.properties"
        const val MAX_FONTS = 32
        const val MAX_TOTAL_BYTES = 256L * 1024 * 1024
        private val ID = Regex("[a-f0-9]{64}")

        fun digest(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(8192)
                while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
            }
            return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        }

        private fun cleanName(name: String) = name.replace('\n', ' ').replace('\r', ' ').trim().take(120)
            .ifEmpty { "Custom font" }

        private fun validateState(state: State) {
            require(state.entries.size <= MAX_FONTS)
            require(state.entries.map { it.id }.distinct().size == state.entries.size)
            require(state.entries.all { ID.matches(it.id) && it.name.isNotBlank() && it.name.length <= 120 })
            require(state.active == DEFAULT || state.entries.any { it.id == state.active })
        }

        fun readManifest(file: File): State {
            require(file.length() in 1..65536)
            val values = Properties().apply { file.reader(Charsets.UTF_8).use(::load) }
            require(values.getProperty("version") == "1")
            val count = values.getProperty("count").toInt()
            require(count in 0..MAX_FONTS)
            return State(values.getProperty("active"), (0 until count).map {
                Entry(values.getProperty("font.$it.id"), values.getProperty("font.$it.name"))
            }).also(::validateState)
        }

        fun writeManifest(file: File, state: State) {
            validateState(state)
            val values = Properties().apply {
                setProperty("version", "1"); setProperty("count", state.entries.size.toString())
                setProperty("active", state.active)
                state.entries.forEachIndexed { index, entry ->
                    setProperty("font.$index.id", entry.id); setProperty("font.$index.name", entry.name)
                }
            }
            FileOutputStream(file).use { output ->
                val writer = output.writer(Charsets.UTF_8)
                values.store(writer, null); writer.flush(); output.fd.sync()
            }
        }
    }
}
