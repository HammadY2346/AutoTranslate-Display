package com.autotranslate.display

import com.autotranslate.display.data.GlossaryManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GlossaryManagerTest {

    @Test
    fun resolvesBuiltInCoolApkTerms() {
        assertEquals("CoolApk", GlossaryManager.lookup("酷安"))
        assertEquals("Flashing ROM", GlossaryManager.lookup("刷机"))
        assertEquals("Magisk", GlossaryManager.lookup("面具"))
        assertEquals("Comments", GlossaryManager.lookup("评论区"))
    }

    @Test
    fun customOverrideTakesPrecedence() {
        val custom = mapOf("酷安" to "CoolMarket", "自定义" to "CustomTerm")
        assertEquals("CoolMarket", GlossaryManager.lookup("酷安", custom))
        assertEquals("CustomTerm", GlossaryManager.lookup("自定义", custom))
        assertNull(GlossaryManager.lookup("未知词条", custom))
    }
}
