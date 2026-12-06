package com.autotranslate.display

import com.autotranslate.display.util.CjkDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CjkDetectorTest {

    @Test
    fun detectsChineseCharacters() {
        assertTrue(CjkDetector.containsCjk("酷安数码"))
        assertTrue(CjkDetector.containsCjk("Hello 评论区 123"))
        assertFalse(CjkDetector.containsCjk("CoolApk Settings 123"))
        assertFalse(CjkDetector.containsCjk(""))
    }

    @Test
    fun filtersUrlsAndBlanks() {
        assertFalse(CjkDetector.shouldTranslate("   "))
        assertFalse(CjkDetector.shouldTranslate("https://www.coolapk.com/apk/123"))
        assertTrue(CjkDetector.shouldTranslate("发现更多酷图"))
    }

    @Test
    fun normalizesWhitespace() {
        assertEquals("酷安 热榜", CjkDetector.normalizeKey("  酷安   热榜  "))
    }
}
