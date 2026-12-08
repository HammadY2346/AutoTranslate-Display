package com.autotranslate.display

import com.autotranslate.display.util.SpannedSegmenter
import com.autotranslate.display.util.SpannedSegmenter.Segment
import com.autotranslate.display.util.SpannedSegmenter.SpanRange
import org.junit.Assert.assertEquals
import org.junit.Test

class SpannedSegmenterTest {

    @Test
    fun splitsCoolApkPostWithTrailingEmojis() {
        val text = "散了吧、类原生项目告废、惨败收场[e1][e2]"
        val e1 = text.indexOf("[e1]")
        val e2 = text.indexOf("[e2]")
        val ranges = listOf(SpanRange(e1, e1 + 4), SpanRange(e2, e2 + 4))
        val segments = SpannedSegmenter.split(text, ranges)

        assertEquals(2, segments.size)
        assertEquals(Segment.Text(0, e1, "散了吧、类原生项目告废、惨败收场"), segments[0])
        assertEquals(Segment.Protected(e1, text.length), segments[1])
    }

    @Test
    fun splitsCoolApkInlineLinkIcon() {
        val text = "项目地址：*查看链接 查看更多"
        val starIndex = text.indexOf('*')
        val segments = SpannedSegmenter.split(text, listOf(SpanRange(starIndex, starIndex + 1)))

        assertEquals(3, segments.size)
        assertEquals(Segment.Text(0, 5, "项目地址："), segments[0])
        assertEquals(Segment.Protected(5, 6), segments[1])
        assertEquals(Segment.Text(6, text.length, "查看链接 查看更多"), segments[2])
    }

    @Test
    fun mergesOverlappingProtectedRanges() {
        val text = "前缀ABC后缀"
        val segments = SpannedSegmenter.split(text, listOf(SpanRange(2, 4), SpanRange(3, 5)))

        assertEquals(3, segments.size)
        assertEquals(Segment.Text(0, 2, "前缀"), segments[0])
        assertEquals(Segment.Protected(2, 5), segments[1])
        assertEquals(Segment.Text(5, 7, "后缀"), segments[2])
    }

    @Test
    fun returnsSingleTextSegmentWhenNoProtectedRanges() {
        val text = "我的红魔 WiFi 老是没网"
        val segments = SpannedSegmenter.split(text, emptyList())

        assertEquals(1, segments.size)
        assertEquals(Segment.Text(0, text.length, text), segments[0])
    }
}
