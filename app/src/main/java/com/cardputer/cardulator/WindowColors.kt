package com.cardputer.cardulator

import android.os.Build
import android.view.Window

/** Android 15 and later draw the themed content behind the system bars. */
@Suppress("DEPRECATION")
internal fun Window.applyLegacyBarColors(color: Int, includeNavigationBar: Boolean = false) {
    if (Build.VERSION.SDK_INT >= 35) return
    statusBarColor = color
    if (includeNavigationBar) navigationBarColor = color
}
