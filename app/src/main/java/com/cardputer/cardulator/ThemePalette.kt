package com.cardputer.cardulator

import android.graphics.Color
import androidx.core.graphics.ColorUtils
import io.github.aroum.android.common.ThemeColors
import io.github.aroum.android.common.ThemeJson
import io.github.aroum.android.common.ThemeJson.Variant
import org.json.JSONObject

/** Resolves Droidulator's UI colors from a light or dark ANSI palette. */
object ThemePalette {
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

    internal fun applyCustomTheme(entry: ThemeLibrary.Entry?) {
        val root = entry?.let { JSONObject(it.json) }
        customDark = root?.let { ThemeJson.readAnsiIfPresent(it, Variant.DARK) }?.let { Palette(it, dark = true) }
        customLight = root?.let { ThemeJson.readAnsiIfPresent(it, Variant.LIGHT) }?.let { Palette(it, dark = false) }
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
        return ThemeColors.mostContrasting(
            { ColorUtils.calculateContrast(it, fill) }, palette.background, palette.foreground,
        )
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
