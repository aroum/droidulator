package com.cardputer.cardulator

import org.json.JSONArray
import org.json.JSONObject

internal object ThemeLibrary {
    const val KEY = "theme_library"
    const val LEGACY_KEY = "custom_theme_json"
    const val MAX_THEMES = 32
    const val MAX_FILE_BYTES = 32 * 1024
    private const val MAX_NAME_LENGTH = 80

    private val slots = listOf(
        "black", "red", "green", "yellow", "blue", "magenta", "cyan", "white",
        "bright_black", "bright_red", "bright_green", "bright_yellow",
        "bright_blue", "bright_magenta", "bright_cyan", "bright_white"
    )
    private val hexColor = Regex("#[0-9a-fA-F]{6}")

    data class Entry(val name: String, val json: String)
    data class State(val entries: List<Entry> = emptyList(), val selected: Int = 0) {
        init {
            require(entries.size <= MAX_THEMES && selected in 0..entries.size)
        }

        val active get() = entries.getOrNull(selected - 1)

        fun removeSelected(): State {
            require(selected > 0)
            return State(entries.filterIndexed { index, _ -> index != selected - 1 })
        }

        fun add(imports: List<Entry>): State {
            require(imports.isNotEmpty())
            val merged = (entries + imports).distinct()
            return State(merged, merged.indexOf(imports.last()) + 1)
        }
    }

    fun parse(text: String, fallbackName: String): Entry {
        val source = JSONObject(text.trimStart('\uFEFF'))
        val declaredName = source.opt("name")
        require(declaredName == null || declaredName is String)
        val name = (declaredName as? String)?.trim()?.takeIf { it.isNotEmpty() }
            ?: fallbackName.trim().take(MAX_NAME_LENGTH).ifEmpty { "Custom theme" }
        require(name.length <= MAX_NAME_LENGTH)
        val canonical = JSONObject().put("name", name)
        for (mode in listOf("dark", "light")) {
            if (!source.has(mode)) continue
            requireNotNull(readColors(source, mode))
            val colors = source.getJSONObject(mode)
            val normalized = JSONObject()
            for (slot in slots) normalized.put(slot, colors.getString(slot).lowercase())
            canonical.put(mode, normalized)
        }
        require(canonical.has("dark") || canonical.has("light"))
        return Entry(name, canonical.toString())
    }

    fun readColors(root: JSONObject, mode: String): IntArray? {
        if (!root.has(mode)) return null
        val colors = root.getJSONObject(mode)
        require(colors.length() == slots.size)
        return slots.map { slot ->
            val color = colors.get(slot)
            require(color is String && hexColor.matches(color))
            color.substring(1).toInt(16)
        }.toIntArray()
    }

    fun encode(state: State): String = JSONObject().put("selected", state.selected)
        .put("themes", JSONArray(state.entries.map { JSONObject(it.json) })).toString()

    fun decode(raw: String): State {
        val root = JSONObject(raw)
        val records = root.getJSONArray("themes")
        require(records.length() <= MAX_THEMES)
        val entries = (0 until records.length()).map { parse(records.getJSONObject(it).toString(), "Custom theme") }
        require(entries.distinct().size == entries.size)
        val selected = root.get("selected")
        require(selected is Int)
        return State(entries, selected)
    }
}
