package com.cardputer.cardulator

import android.graphics.Color
import androidx.core.graphics.ColorUtils
import org.json.JSONObject

/** Resolves Droidulator's UI colors from a light or dark ANSI palette. */
object ThemePalette {
    private val ansiNames = listOf(
        "black", "red", "green", "yellow", "blue", "magenta", "cyan", "white",
        "bright_black", "bright_red", "bright_green", "bright_yellow",
        "bright_blue", "bright_magenta", "bright_cyan", "bright_white"
    )
    private val hexColor = Regex("#[0-9a-fA-F]{6}")

    // Gruvbox's terminal_color_0 through terminal_color_15, with medium contrast.
    private val builtInDark = Palette(intArrayOf(
        0x282828, 0xcc241d, 0x98971a, 0xd79921, 0x458588, 0xb16286, 0x689d6a, 0xa89984,
        0x928374, 0xfb4934, 0xb8bb26, 0xfabd2f, 0x83a598, 0xd3869b, 0x8ec07c, 0xebdbb2
    ), dark = true)
    private val builtInLight = Palette(intArrayOf(
        0xfbf1c7, 0xcc241d, 0x98971a, 0xd79921, 0x458588, 0xb16286, 0x689d6a, 0x7c6f64,
        0x928374, 0x9d0006, 0x79740e, 0xb57614, 0x076678, 0x8f3f71, 0x427b58, 0x3c3836
    ), dark = false)

    private var customDark: Palette? = null
    private var customLight: Palette? = null
    var isDark: Boolean = true

    private val active: Palette
        get() = if (isDark) customDark ?: builtInDark else customLight ?: builtInLight

    fun loadCustomThemeJson(jsonString: String): Boolean {
        val (dark, light) = runCatching {
            val root = JSONObject(jsonString)
            val dark = parseMode(root, "dark")
            val light = parseMode(root, "light")
            require(dark != null || light != null)
            dark to light
        }.getOrElse { return false }
        customDark = dark
        customLight = light
        return true
    }

    private fun parseMode(root: JSONObject, mode: String): Palette? {
        if (!root.has(mode)) return null
        val colors = root.getJSONObject(mode)
        require(colors.length() == ansiNames.size)
        val rgb = ansiNames.map { name ->
            val color = colors.get(name)
            require(color is String && hexColor.matches(color))
            color.substring(1).toInt(16)
        }.toIntArray()
        return Palette(rgb, dark = mode == "dark")
    }

    fun resetToBuiltIn() {
        customDark = null
        customLight = null
    }

    val bg get() = active.background
    val bgSoft get() = active.surface
    val bgCard get() = active.surface
    val fgText get() = active.foreground
    val fgDim get() = active.dim
    val borderColor get() = active.border
    val aqua get() = active.aqua
    val green get() = active.green
    val yellow get() = active.yellow
    val orange get() = active.orange
    val red get() = active.red
    val purple get() = active.purple
    val blue get() = active.blue
    val rainbowColors get() = active.brackets

    fun textOn(fill: Int): Int {
        val palette = active
        val backgroundContrast = ColorUtils.calculateContrast(palette.background, fill)
        val foregroundContrast = ColorUtils.calculateContrast(palette.foreground, fill)
        return if (backgroundContrast >= foregroundContrast) palette.background else palette.foreground
    }

    private class Palette(rgb: IntArray, dark: Boolean) {
        private val colors = rgb.map { it or Color.BLACK }
        val background = colors[0]
        val foreground = colors[15]
        val dim = colors[7]
        val surface = ColorUtils.blendARGB(background, foreground, if (dark) 0.105f else 0.085f)
        val border = ColorUtils.blendARGB(background, dim, if (dark) 0.33f else 0.65f)
        val red = colors[9]
        val green = colors[if (dark) 2 else 10]
        val yellow = colors[11]
        val blue = colors[12]
        val purple = colors[13]
        val aqua = colors[if (dark) 6 else 14]
        val orange = ColorUtils.blendARGB(yellow, red, if (dark) 0.57f else 0.38f)
        val brackets = listOf(yellow, orange, red, purple, blue, colors[14],
            colors[if (dark) 10 else 2])
    }
}
