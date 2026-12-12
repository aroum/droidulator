package com.cardputer.cardulator

import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

internal object AppFonts {
    var regular: Typeface = Typeface.MONOSPACE
        private set

    fun select(typeface: Typeface) { regular = typeface }

    fun apply(root: View) {
        if (root is TextView) root.setTypeface(regular, root.typeface?.style ?: Typeface.NORMAL)
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) apply(root.getChildAt(index))
        }
    }
}
