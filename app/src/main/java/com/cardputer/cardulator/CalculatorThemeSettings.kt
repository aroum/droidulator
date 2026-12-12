package com.cardputer.cardulator

import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException

internal class CalculatorThemeSettings(private val context: Context) {
    private val preferences = context.getSharedPreferences("droidulator_prefs", Context.MODE_PRIVATE)

    var mode: Int
        get() = preferences.getInt("theme_mode", 0).coerceIn(0, 2)
        set(value) { preferences.edit().putInt("theme_mode", value).apply() }

    fun isLight(configuration: Configuration, mode: Int): Boolean = when (mode) {
        1 -> false
        2 -> true
        else -> (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) != Configuration.UI_MODE_NIGHT_YES
    }

    var library = ThemeLibrary.State()
        private set

    fun restore() {
        val saved = preferences.getString(ThemeLibrary.KEY, null)
        val legacy = preferences.getString(ThemeLibrary.LEGACY_KEY, null)
        library = when {
            saved != null -> runCatching { ThemeLibrary.decode(saved) }.getOrDefault(ThemeLibrary.State())
            legacy != null -> runCatching {
                ThemeLibrary.State().add(listOf(ThemeLibrary.parse(legacy, "Custom theme")))
            }.getOrDefault(ThemeLibrary.State())
            else -> ThemeLibrary.State()
        }
        if (saved == null && legacy != null && library.entries.isNotEmpty()) save(library)
        ThemePalette.applyCustomTheme(library.active)
    }

    fun select(position: Int) = save(library.copy(selected = position))

    fun deleteSelected() = save(library.removeSelected())

    fun importThemes(uris: List<Uri>) {
        require(uris.size in 1..ThemeLibrary.MAX_THEMES)
        val entries = uris.map { uri ->
            val name = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            }.getOrNull()?.removeSuffix(".json").orEmpty()
            val stream = context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException()
            val json = stream.use { input ->
                val buffer = ByteArray(8192)
                val output = ByteArrayOutputStream()
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(output.size() + count <= ThemeLibrary.MAX_FILE_BYTES) { "Theme file exceeds 32 KiB" }
                    output.write(buffer, 0, count)
                }
                output.toString("UTF-8")
            }
            ThemeLibrary.parse(json, name)
        }
        save(library.add(entries))
    }

    private fun save(state: ThemeLibrary.State) {
        preferences.edit().putString(ThemeLibrary.KEY, ThemeLibrary.encode(state))
            .remove(ThemeLibrary.LEGACY_KEY).apply()
        library = state
        ThemePalette.applyCustomTheme(state.active)
    }
}
