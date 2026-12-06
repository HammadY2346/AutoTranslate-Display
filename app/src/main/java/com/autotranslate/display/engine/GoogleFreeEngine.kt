package com.autotranslate.display.engine

import com.autotranslate.display.util.BatchCodec
import org.json.JSONArray
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Free Google Translate endpoint client using HttpURLConnection + BatchCodec.
 */
class GoogleFreeEngine : TranslationEngine {

    override val type: EngineType = EngineType.GOOGLE_FREE

    override fun translateBatch(texts: List<String>): Map<String, String> {
        if (texts.isEmpty()) return emptyMap()
        val results = LinkedHashMap<String, String>()
        for (chunk in texts.distinct().chunked(20)) {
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

    fun translateSingle(text: String): String? {
        if (text.isBlank()) return null
        return try {
            val encoded = URLEncoder.encode(text, StandardCharsets.UTF_8.name())
            val endpoint =
                "https://translate.googleapis.com/translate_a/single?client=gtx&sl=zh-CN&tl=en&dt=t&q=$encoded"
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6000
                readTimeout = 8000
                setRequestProperty("User-Agent", "Mozilla/5.0")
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
