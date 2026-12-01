package com.fontlens

import android.app.Application
import com.fontlens.data.FontRepository
import com.fontlens.utils.ThemeManager

class FontLensApp : Application() {
    override fun onCreate() {
        super.onCreate()
        FontRepository.init(this)
        ThemeManager.applyNightMode(FontRepository.settings)
    }
}
