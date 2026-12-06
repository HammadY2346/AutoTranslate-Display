package com.autotranslate.display

import android.app.Application
import com.autotranslate.display.engine.TranslationRepository

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        TranslationRepository.getInstance(this)
    }
}
