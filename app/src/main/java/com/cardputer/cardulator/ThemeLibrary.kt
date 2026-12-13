package com.cardputer.cardulator

import io.github.aroum.android.common.ThemeJson
import org.json.JSONArray
import org.json.JSONObject

internal object ThemeLibrary {
    const val KEY = "theme_library"
    const val LEGACY_KEY = "custom_theme_json"
    const val MAX_THEMES = 32
    const val MAX_FILE_BYTES = 32 * 1024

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
        val canonical = ThemeJson.normalizeAnsi(text.trimStart('\uFEFF'), fallbackName)
        return Entry(canonical.getString("name"), canonical.toString())
    }

    fun readColors(root: JSONObject, variant: ThemeJson.Variant): IntArray? {
        if (!root.has(variant.key())) return null
        return ThemeJson.readAnsi(root, variant)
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
