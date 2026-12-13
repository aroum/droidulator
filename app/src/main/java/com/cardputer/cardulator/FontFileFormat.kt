package com.cardputer.cardulator

import io.github.aroum.android.common.SfntFonts
import java.io.File
import java.util.EnumSet

/** Check the SFNT container before asking Android to decode the font. */
internal object FontFileFormat {
    const val MAX_BYTES = 16 * 1024 * 1024
    private val formats = EnumSet.allOf(SfntFonts.Format::class.java)

    fun validate(file: File) {
        SfntFonts.validate(file, MAX_BYTES.toLong(), formats)
    }

    /** Prefer the full display name so different styles of a family stay distinguishable. */
    fun displayName(file: File): String? = runCatching {
        val selector = SfntFonts.NameSelector(::rank, ::label)
        SfntFonts.readNames(file, MAX_BYTES, selector)
        selector.name()
    }.getOrNull()

    private fun rank(record: SfntFonts.NameRecord): Int {
        val namePriority = record.displayNamePriority()
        if (namePriority == 0) return 0
        val platform = record.platform()
        val language = record.language()
        val english = platform == 3 && (language and 0x3ff) == 9 || platform == 1 && language == 0
        return namePriority * 4 + (if (english) 2 else 0) + (if (record.isUnicode) 1 else 0)
    }

    private fun label(record: SfntFonts.NameRecord): String? {
        if (record.contents().remaining() > 1024) return null
        return record.decodeStandard()?.filterNot { it.isISOControl() }?.trim()?.take(120)
            ?.takeUnless { '\uFFFD' in it }
    }
}
