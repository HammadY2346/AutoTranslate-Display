package com.autotranslate.display.engine

import com.autotranslate.display.util.BatchCodec
import org.json.JSONArray
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Free Google Translate endpoint client using HttpURLConnection + BatchCodec.
 * Uses POST for long payloads to avoid URL length (HTTP 414) failures on long posts.
 */
class GoogleFreeEngine : TranslationEngine {

    override val type: EngineType = EngineType.GOOGLE_FREE

    override fun translateBatch(texts: List<String>): Map<String, String> {
        if (texts.isEmpty()) return emptyMap()
        val results = LinkedHashMap<String, String>()
        for (chunk in chunkBySize(texts)) {
            if (chunk.size == 1) {
                val single = translateSingle(chunk[0])
                if (!single.isNullOrBlank()) {
                    results[chunk[0]] = single
                }
                continue
            }
            val combined = BatchCodec.encode(chunk)
            val translatedCombined = translateSingle(combined)
            val decoded = translatedCombined?.let { BatchCodec.decode(it, chunk.size) }
            if (decoded != null) {
                for (i in chunk.indices) {
                    val out = decoded[i]
                    if (out.isNotBlank()) {
                        results[chunk[i]] = out
                    }
                }
            } else {
                // Fallback to per-item translation if batch delimiter count drifted
                for (item in chunk) {
                    val single = translateSingle(item)
                    if (!single.isNullOrBlank()) {
                        results[item] = single
                    }
                }
            }
        }
        return results
    }

    fun translateEnToZh(text: String): String? {
        return translateSingle(text, sourceLang = "en", targetLang = "zh-CN")
    }

    fun translateSingle(
        text: String,
        sourceLang: String = "zh-CN",
        targetLang: String = "en"
    ): String? {
        if (text.isBlank()) return null
        return try {
            val encoded = URLEncoder.encode(text, StandardCharsets.UTF_8.name())
            val conn = if (encoded.length <= 1000) {
                val endpoint =
                    "https://translate.googleapis.com/translate_a/single?client=gtx&sl=$sourceLang&tl=$targetLang&dt=t&q=$encoded"
                (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8000
                    readTimeout = 15000
                    setRequestProperty("User-Agent", "Mozilla/5.0")
                }
            } else {
                val endpoint =
                    "https://translate.googleapis.com/translate_a/single?client=gtx&sl=$sourceLang&tl=$targetLang&dt=t"
                (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 8000
                    readTimeout = 15000
                    setRequestProperty("User-Agent", "Mozilla/5.0")
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                }.also { c ->
                    OutputStreamWriter(c.outputStream, StandardCharsets.UTF_8).use {
                        it.write("q=$encoded")
                    }
                }
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) return null
                val body = BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8))
                    .use { it.readText() }
                parseGtxResponse(body)
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        fun chunkBySize(
            texts: List<String>,
            maxItems: Int = 12,
            maxChars: Int = 1000
        ): List<List<String>> {
            val distinct = texts.distinct()
            if (distinct.isEmpty()) return emptyList()

            val chunks = ArrayList<List<String>>()
            var current = ArrayList<String>()
            var currentChars = 0

            for (item in distinct) {
                val itemLen = item.length
                val wouldExceedItems = current.size >= maxItems
                val wouldExceedChars = current.isNotEmpty() && (currentChars + itemLen > maxChars)
                if (wouldExceedItems || wouldExceedChars) {
                    chunks.add(current)
                    current = ArrayList()
                    currentChars = 0
                }
                current.add(item)
                currentChars += itemLen
            }
            if (current.isNotEmpty()) {
                chunks.add(current)
            }
            return chunks
        }

        fun parseGtxResponse(json: String): String? {
            return try {
                val root = JSONArray(json)
                val segments = root.optJSONArray(0) ?: return null
                val sb = StringBuilder()
                for (i in 0 until segments.length()) {
                    val seg = segments.optJSONArray(i) ?: continue
                    val piece = seg.optString(0, "")
                    if (piece.isNotEmpty()) {
                        sb.append(piece)
                    }
                }
                val out = sb.toString().trim()
                out.ifEmpty { null }
            } catch (_: Exception) {
                null
            }
        }
    }
}
