package com.fontlens.ui

import android.text.TextUtils
import android.widget.TextView

/**
 * Long single-line names scroll slowly right-to-left instead of ending in "…". The platform marquee only moves when
 * the text really overflows its width, waits briefly before it starts and again before each restart, so text that fits
 * stays still. Needs a bounded width (0dp/weight or match_parent) to know when it overflows.
 */
object Marquee {
    fun apply(tv: TextView) {
        tv.isSingleLine = true
        tv.ellipsize = TextUtils.TruncateAt.MARQUEE
        tv.marqueeRepeatLimit = -1
        tv.isHorizontalFadingEdgeEnabled = true
        tv.isSelected = false
        tv.isSelected = true            // the marquee runs only on a selected/focused view; toggling restarts it after a rebind
    }
}
