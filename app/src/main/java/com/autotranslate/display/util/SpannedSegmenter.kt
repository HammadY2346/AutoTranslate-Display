package com.autotranslate.display.util

/**
 * Splits a string around protected span ranges (such as ImageSpan/ReplacementSpan emojis or icons)
 * so text segments can be translated independently while keeping embedded drawables intact.
 */
object SpannedSegmenter {

    data class SpanRange(val start: Int, val end: Int)

    sealed class Segment {
        data class Text(val start: Int, val end: Int, val content: String) : Segment()
        data class Protected(val start: Int, val end: Int) : Segment()
    }

    fun split(text: String, protectedRanges: List<SpanRange>): List<Segment> {
        if (text.isEmpty()) return emptyList()
        val length = text.length

        val normalized = protectedRanges
            .map { SpanRange(it.start.coerceIn(0, length), it.end.coerceIn(0, length)) }
            .filter { it.start < it.end }
            .sortedWith(compareBy<SpanRange> { it.start }.thenBy { it.end })

        if (normalized.isEmpty()) {
            return listOf(Segment.Text(0, length, text))
        }

        val merged = ArrayList<SpanRange>(normalized.size)
        for (range in normalized) {
            if (merged.isEmpty()) {
                merged.add(range)
            } else {
                val last = merged[merged.lastIndex]
                if (range.start <= last.end) {
                    merged[merged.lastIndex] = SpanRange(last.start, maxOf(last.end, range.end))
                } else {
                    merged.add(range)
                }
            }
        }

        val result = ArrayList<Segment>(merged.size * 2 + 1)
        var cursor = 0
        for (prot in merged) {
            if (cursor < prot.start) {
                result.add(Segment.Text(cursor, prot.start, text.substring(cursor, prot.start)))
            }
            result.add(Segment.Protected(prot.start, prot.end))
            cursor = prot.end
        }
        if (cursor < length) {
            result.add(Segment.Text(cursor, length, text.substring(cursor, length)))
        }
        return result
    }
}
