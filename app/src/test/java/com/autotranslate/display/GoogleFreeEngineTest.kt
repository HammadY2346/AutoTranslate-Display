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
}
