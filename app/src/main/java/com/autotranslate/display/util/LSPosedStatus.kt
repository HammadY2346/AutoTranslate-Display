package com.autotranslate.display.util

import android.content.Context
import com.autotranslate.display.data.PrefsManager

/**
 * Detects whether LSPosed is active either via self-hook or via LSPosed's XSharedPreferences
 * (which unlocks Context.MODE_WORLD_READABLE for enabled modules with xposedsharedprefs=true).
 */
object LSPosedStatus {

    @JvmField
    @Volatile
    var selfHooked: Boolean = false

    @JvmStatic
    fun isSelfHooked(): Boolean = selfHooked || System.nanoTime() < 0L

    fun isModuleActive(context: Context): Boolean {
        return isSelfHooked() || PrefsManager(context).isWorldReadableActive
    }
}
