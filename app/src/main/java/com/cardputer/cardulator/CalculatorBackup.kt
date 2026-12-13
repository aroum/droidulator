package com.cardputer.cardulator

import io.github.aroum.android.common.FileDigests
import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID

internal class CalculatorBackup(private val context: Context, private val fonts: CalculatorFontSettings) {
    data class Prepared(val engine: CardulatorEngine, val state: CalculatorStateCodec.State,
        val font: CalculatorFontSettings.Selection)
    private val preferences = context.getSharedPreferences("droidulator_prefs", Context.MODE_PRIVATE)

    private fun staging(): File = File(context.cacheDir, "backup-${UUID.randomUUID()}").also { check(it.mkdirs()) }
    private fun settings(): Map<String, Any> = preferences.all.filterKeys { it in KEYS }.mapValues { it.value!! }

    private fun writeSettings(values: Map<String, Any>) {
        val editor = preferences.edit()
        KEYS.forEach(editor::remove)
        for ((key, value) in values) when (value) {
            is Boolean -> editor.putBoolean(key, value)
            is Int -> editor.putInt(key, value)
            is String -> editor.putString(key, value)
            else -> error("Unsupported preference type")
        }
        check(editor.commit()) { "Cannot save preferences" }
    }

    private fun readSettings(file: File): Map<String, Any> {
        val json = JSONObject(file.readText())
        val values = linkedMapOf<String, Any>()
        for (key in json.keys()) {
            require(key in KEYS)
            val value = json.get(key)
            when (key) {
                in BOOLEANS -> require(value is Boolean)
                "theme_mode" -> require(value is Int && value in 0..2)
                "fmt_mode" -> require(value is Int && value in 0..4)
                "fmt_precision" -> require(value is Int && value in 0..12)
                ThemeLibrary.LEGACY_KEY -> { require(value is String); JSONObject(value) }
                ThemeLibrary.KEY -> { require(value is String); ThemeLibrary.decode(value) }
            }
            values[key] = value
        }
        return values
    }

    fun export(uri: Uri, state: CalculatorStateCodec.State) {
        val stage = staging()
        try {
            val files = linkedMapOf<String, File>()
            fun text(name: String, value: String) {
                val file = File(stage, name); file.parentFile!!.mkdirs(); file.writeText(value)
                files[name] = file
            }
            val stateJson = CalculatorStateCodec.encode(state)
            CalculatorStateCodec.decode(stateJson) // Never produce an archive this version cannot restore.
            text("state.json", stateJson.toString())
            text("settings.json", JSONObject(settings() + ("degrees_mode" to state.degrees)).toString())
            val library = fonts.library.state()
            val manifest = File(stage, "fonts/${FontLibrary.INDEX}"); manifest.parentFile!!.mkdirs()
            FontLibrary.writeManifest(manifest, library)
            files["fonts/${FontLibrary.INDEX}"] = manifest
            for (entry in library.entries) {
                val file = fonts.library.file(entry.id)
                FontFileFormat.validate(file)
                require(FileDigests.sha256(file) == entry.id)
                files["fonts/${entry.id}.sfnt"] = file
            }
            val archive = File(stage, "backup.zip")
            archive.outputStream().use { PortableBackup.write(it, files) }
            val output = context.contentResolver.openOutputStream(uri, "wt") ?: throw FileNotFoundException()
            output.use { target -> archive.inputStream().use { it.copyTo(target) } }
        } finally { stage.deleteRecursively() }
    }

    fun restore(uri: Uri, previousEngine: CardulatorEngine): Prepared {
        val stage = staging()
        var prepared: CardulatorEngine? = null
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException()
            val files = input.use { PortableBackup.read(it, stage) }
            val json = JSONObject(files.getValue("state.json").readText())
            val state = CalculatorStateCodec.decode(json)
            val importedSettings = readSettings(files.getValue("settings.json")) + ("degrees_mode" to state.degrees)
            fonts.validateBackup(File(stage, "fonts"))
            val engine = CardulatorEngine().also { prepared = it; it.initializeOnce() }
            CalculatorStateCodec.install(engine, state)

            val userData = UserDataStorage(context)
            val previousData = userData.read()
            val previousSettings = settings()
            val previousFonts = fonts.library.state()
            val previousPlots = previousEngine.nativeGetPlotLines()
            val previousLimits = previousEngine.nativeGetPlotLimits()
            val plots = PlotStateStorage(context)
            try {
                val font = fonts.importBackup(File(stage, "fonts"))
                plots.saveAndWait(state.plots, state.limits)
                userData.write(json.toString())
                writeSettings(importedSettings)
                prepared = null
                return Prepared(engine, state, font)
            } catch (failure: Exception) {
                runCatching {
                    val installed = fonts.library.state()
                    fonts.library.save(previousFonts)
                    val previousIds = previousFonts.entries.map { it.id }.toSet()
                    installed.entries.filterNot { it.id in previousIds }
                        .forEach { fonts.library.file(it.id).delete() }
                }
                runCatching { plots.saveAndWait(previousPlots, previousLimits) }
                runCatching {
                    if (previousData != null) userData.write(previousData)
                    else android.util.AtomicFile(File(context.filesDir, "user_data.json")).delete()
                }
                runCatching { writeSettings(previousSettings) }
                throw failure
            }
        } finally {
            prepared?.close()
            stage.deleteRecursively()
        }
    }

    private companion object {
        val BOOLEANS = setOf("digit_grouping", "hide_welcome", "auto_pair", "enter_send_mode", "show_evars", "toolbar_haptics", "degrees_mode")
        val KEYS = BOOLEANS + setOf("theme_mode", "fmt_mode", "fmt_precision", ThemeLibrary.KEY, ThemeLibrary.LEGACY_KEY)
    }
}
