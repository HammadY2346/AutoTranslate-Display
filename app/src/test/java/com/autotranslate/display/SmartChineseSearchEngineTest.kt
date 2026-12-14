package com.autotranslate.display

import com.autotranslate.display.search.SmartChineseSearchEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartChineseSearchEngineTest {

    @Test
    fun mapsRedMagicModdingAndWifiTermsToForumSlang() {
        val suggestions = SmartChineseSearchEngine.buildLocalSuggestions(
            englishPrompt = "redmagic 10 pro custom rom wifi disconnect fix",
            naturalZhTranslation = "红魔10Pro自定义ROM WiFi断开连接修复"
        )

        assertTrue(suggestions.isNotEmpty())
        val top = suggestions.first()
        assertTrue(top.chineseQuery.contains("红魔10Pro"))
        assertTrue(top.chineseQuery.contains("刷机") || top.chineseQuery.contains("类原生"))
        assertTrue(suggestions.any { it.badge == "Fix / Guide" && it.chineseQuery.contains("解决 教程") })
        assertTrue(suggestions.any { it.badge == "Natural Chinese" })
    }

    @Test
    fun deduplicatesIdenticalQueries() {
        val suggestions = SmartChineseSearchEngine.buildLocalSuggestions(
            englishPrompt = "magisk",
            naturalZhTranslation = "面具"
        )
        val distinctQueries = suggestions.map { it.chineseQuery.lowercase() }.distinct()
        assertEquals(suggestions.size, distinctQueries.size)
    }

    @Test
    fun extractsOnlyUnmappedContentWords() {
        val unmapped = SmartChineseSearchEngine.extractUnmappedEnglish(
            "how to fix redmagic 10 pro bypass charging thermal overheating"
        )
        assertEquals("", unmapped)

        val partial = SmartChineseSearchEngine.extractUnmappedEnglish(
            "redmagic 10 pro dolby atmos patch"
        )
        assertEquals("dolby atmos patch", partial)
    }
}
