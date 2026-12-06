package com.autotranslate.display.util

/**
 * Utility for detecting CJK characters and filtering strings that should not be translated.
 */
object CjkDetector {

    private val URL_REGEX = Regex("^https?://\\S+$", RegexOption.IGNORE_CASE)
    private val MULTI_SPACE_REGEX = Regex("[ \\t]+")

    fun containsCjk(text: CharSequence?): Boolean {
        if (text.isNullOrBlank()) return false
        for (i in 0 until text.length) {
            val ch = text[i]
            if (isCjkChar(ch)) return true
        }
        return false
    }

    fun isCjkChar(ch: Char): Boolean {
        val code = ch.code
        return (code in 0x4E00..0x9FFF) ||
            (code in 0x3400..0x4DBF) ||
            (code in 0xF900..0xFAFF)
    }

    fun shouldTranslate(text: CharSequence?): Boolean {
        if (text.isNullOrBlank()) return false
        val str = text.toString().trim()
        if (str.isEmpty() || str.length > 3500) return false
        if (URL_REGEX.matches(str)) return false
        return containsCjk(str)
    }

    fun normalizeKey(text: String): String {
        return text.trim().replace(MULTI_SPACE_REGEX, " ")
    }
}
