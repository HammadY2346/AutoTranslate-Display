package com.autotranslate.display

import com.autotranslate.display.engine.GoogleFreeEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GoogleFreeEngineTest {

    @Test
    fun parsesMultiSegmentGtxResponse() {
        val sampleJson = """[[["CoolApk ","酷安",null,null,1],["Today's Hot List","今日热榜",null,null,1]],null,"zh-CN"]"""
        val parsed = GoogleFreeEngine.parseGtxResponse(sampleJson)
        assertEquals("CoolApk Today's Hot List", parsed)
    }

    @Test
    fun returnsNullOnMalformedJson() {
        assertNull(GoogleFreeEngine.parseGtxResponse("not-json"))
    }

    @Test
    fun chunksByCharacterBudgetWithoutDroppingLongItems() {
        val short = "短句".repeat(100) // 200 chars
        val longItem = "长文".repeat(700) // 1400 chars (> maxChars 1000)
        val items = listOf(short, "${short}A", "${short}B", longItem, "${short}C", "${short}D", "${short}E")
        val chunks = GoogleFreeEngine.chunkBySize(items, maxItems = 12, maxChars = 1000)

        assertEquals(items.size, chunks.flatten().size)
        // First 3 short items fit (600 chars); longItem goes into its own chunk; remaining 3 fit together
        assertEquals(3, chunks.size)
        assertEquals(listOf(longItem), chunks[1])
    }
}
