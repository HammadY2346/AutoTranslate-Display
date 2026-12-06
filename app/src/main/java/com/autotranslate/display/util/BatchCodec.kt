package com.autotranslate.display.util

/**
 * Joins and splits batches of strings with a sentinel delimiter so HTTP/engine calls
 * can translate many UI labels in one round-trip.
 */
object BatchCodec {

    private const val DELIM = "\n§§§\n"
    private const val ESCAPED_SENTINEL = "§§ §"
    private val SPLIT_REGEX = Regex("\\s*§{3,}\\s*")

    fun encode(items: List<String>): String {
        return items.joinToString(DELIM) { item ->
            item.replace("§§§", ESCAPED_SENTINEL)
        }
    }

    fun decode(translatedCombined: String, expectedCount: Int): List<String>? {
        if (expectedCount <= 0) return emptyList()
        if (expectedCount == 1) return listOf(translatedCombined.trim())
        val parts = translatedCombined.split(SPLIT_REGEX).map { it.trim() }
        if (parts.size != expectedCount) return null
        return parts
    }
}
