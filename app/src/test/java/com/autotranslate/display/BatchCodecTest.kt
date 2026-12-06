package com.autotranslate.display

import com.autotranslate.display.util.BatchCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatchCodecTest {

    @Test
    fun encodesAndDecodesMatchingCounts() {
        val items = listOf("首页", "发现", "评论区")
        val encoded = BatchCodec.encode(items)
        val decoded = BatchCodec.decode("Home\n§§§\nDiscover\n§§§\nComments", items.size)
        assertEquals(listOf("Home", "Discover", "Comments"), decoded)
        assertEquals("首页\n§§§\n发现\n§§§\n评论区", encoded)
    }

    @Test
    fun returnsNullOnCountMismatch() {
        val decoded = BatchCodec.decode("Home\n§§§\nDiscover", 3)
        assertNull(decoded)
    }

    @Test
    fun handlesSingleItemWithoutDelimiter() {
        val decoded = BatchCodec.decode("CoolApk", 1)
        assertEquals(listOf("CoolApk"), decoded)
    }
}
