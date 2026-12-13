package com.cardputer.cardulator

import io.github.aroum.android.common.ThemeJson.Variant
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ThemeLibraryTest {
    @Test
    fun preservesStoredThemeAndLeavesMissingVariantUnset() {
        val dark = JSONObject("""{
            "black":"#282828","red":"#cc241d","green":"#98971a","yellow":"#d79921",
            "blue":"#458588","magenta":"#b16286","cyan":"#689d6a","white":"#a89984",
            "bright_black":"#928374","bright_red":"#fb4934","bright_green":"#b8bb26",
            "bright_yellow":"#fabd2f","bright_blue":"#83a598","bright_magenta":"#d3869b",
            "bright_cyan":"#8ec07c","bright_white":"#ebdbb2"
        }""")
        val stored = JSONObject().put("name", "Existing dark theme").put("dark", dark)
        val library = JSONObject().put("selected", 1).put("themes", org.json.JSONArray().put(stored))
        val parsed = ThemeLibrary.decode(library.toString())
        val theme = JSONObject(requireNotNull(parsed.active).json)
        assertEquals("Existing dark theme", parsed.active?.name)
        assertEquals(0x282828, requireNotNull(ThemeLibrary.readColors(theme, Variant.DARK))[0])
        assertEquals(0xebdbb2, requireNotNull(ThemeLibrary.readColors(theme, Variant.DARK))[15])
        assertNull(ThemeLibrary.readColors(theme, Variant.LIGHT))
        assertEquals(parsed, ThemeLibrary.decode(ThemeLibrary.encode(parsed)))
    }
}
