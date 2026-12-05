package com.fontlens.ui

import android.text.TextUtils
import android.widget.TextView

/**
 * Long single-line texts: truncated with "…" normally, but scrolled slowly right-to-left when the system font size is
 * "Large" or bigger (font scale >= 1.15). The platform marquee only moves when the text really overflows, waits briefly
 * before it starts and again before it restarts, so text that fits stays still.
 */
object Marquee {
    private const val LARGE_FONT_SCALE = 1.15f

    fun isLargeText(tv: TextView) = tv.resources.configuration.fontScale >= LARGE_FONT_SCALE

    fun apply(tv: TextView) {
        tv.isSingleLine = true
        if (isLargeText(tv)) {
            tv.ellipsize = TextUtils.TruncateAt.MARQUEE
            tv.marqueeRepeatLimit = -1
            tv.isHorizontalFadingEdgeEnabled = true
            tv.isSelected = true            // marquee runs only on a selected view
        } else {
            tv.ellipsize = TextUtils.TruncateAt.END
            tv.isHorizontalFadingEdgeEnabled = false
            tv.isSelected = false
        }
    }
}
