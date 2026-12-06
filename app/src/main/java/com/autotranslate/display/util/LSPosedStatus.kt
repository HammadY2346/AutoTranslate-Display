package com.autotranslate.display.util

/**
 * Hooked by MainHook inside our own process to return true when LSPosed is active.
 */
object LSPosedStatus {
    @JvmStatic
    fun isModuleActive(): Boolean = false
}
