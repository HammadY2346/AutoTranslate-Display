package com.autotranslate.display.engine

import com.autotranslate.display.data.PrefsManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * Custom LLM / API translation engine supporting OpenAI-compatible, Gemini, and DeepL endpoints.
 */
class CustomApiEngine(
    private val providerProvider: () -> String,
    private val urlProvider: () -> String,
    private val keyProvider: () -> String,
    private val modelProvider: () -> String
) : TranslationEngine {

    constructor(prefs: PrefsManager) : this(
        providerProvider = { prefs.customApiProvider },
        urlProvider = { prefs.customApiUrl },
        keyProvider = { prefs.customApiKey },
        modelProvider = { prefs.customApiModel }
    )

    override val type: EngineType = EngineType.CUSTOM_API

    override fun translateBatch(texts: List<String>): Map<String, String> {
        if (texts.isEmpty()) return emptyMap()
        val apiKey = keyProvider()
        if (apiKey.isBlank()) return emptyMap()

        val provider = providerProvider()
        val results = LinkedHashMap<String, String>()
        for (chunk in texts.distinct().chunked(20)) {
            val chunkResult = when (provider) {
                PrefsManager.PROVIDER_GEMINI -> translateWithGemini(chunk, apiKey, modelProvider())
                PrefsManager.PROVIDER_DEEPL -> translateWithDeepL(chunk, urlProvider(), apiKey)
                else -> translateWithOpenAi(chunk, urlProvider(), apiKey, modelProvider())
            }
            results.putAll(chunkResult)
        }
        return results
    }

    private fun translateWithOpenAi(
        items: List<String>,
        url: String,
        apiKey: String,
        model: String
    ): Map<String, String> {
        val targetUrl = url.ifBlank { "https://api.openai.com/v1/chat/completions" }
        val payload = JSONObject().apply {
            put("model", model.ifBlank { "gpt-4o-mini" })
            put("temperature", 0.1)
            put("messages", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "system")
                    put(
                        "content",
                        "Translate each Chinese Android UI/social post string in the JSON array into natural concise English. Return ONLY a JSON array of translated strings in the exact same order and length."
                    )
                })
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", JSONArray(items).toString())
                })
            })
        }

        val response = postJson(
            url = targetUrl,
            body = payload.toString(),
            headers = mapOf("Authorization" to "Bearer $apiKey")
        ) ?: return emptyMap()

        return try {
            val root = JSONObject(response)
            val content = root.getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content")
            parseJsonArrayResponse(items, content)
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun translateWithGemini(
        items: List<String>,
        apiKey: String,
        model: String
    ): Map<String, String> {
        val chosenModel = model.ifBlank { "gemini-2.0-flash" }
        val endpoint =
            "https://generativelanguage.googleapis.com/v1beta/models/$chosenModel:generateContent?key=$apiKey"
        val prompt =
            "Translate each Chinese Android UI/social post string in this JSON array into natural concise English. Return ONLY a JSON array of strings in the exact same order and length:\n${JSONArray(items)}"
        val payload = JSONObject().apply {
            put("contents", JSONArray().apply {
                put(JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply { put("text", prompt) })
                    })
                })
            })
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.1)
            })
        }

        val response = postJson(endpoint, payload.toString(), emptyMap()) ?: return emptyMap()
        return try {
            val root = JSONObject(response)
            val text = root.getJSONArray("candidates")
                .getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")
            parseJsonArrayResponse(items, text)
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun translateWithDeepL(
        items: List<String>,
        url: String,
        apiKey: String
    ): Map<String, String> {
        val targetUrl = url.ifBlank { "https://api-free.deepl.com/v2/translate" }
        val payload = JSONObject().apply {
            put("text", JSONArray(items))
            put("source_lang", "ZH")
            put("target_lang", "EN")
        }
        val response = postJson(
            url = targetUrl,
            body = payload.toString(),
            headers = mapOf("Authorization" to "DeepL-Auth-Key $apiKey")
        ) ?: return emptyMap()

        return try {
            val translations = JSONObject(response).getJSONArray("translations")
            val map = LinkedHashMap<String, String>()
            for (i in 0 until minOf(items.size, translations.length())) {
                val out = translations.getJSONObject(i).optString("text", "").trim()
                if (out.isNotEmpty()) {
                    map[items[i]] = out
                }
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun postJson(
        url: String,
        body: String,
        headers: Map<String, String>
    ): String? {
        return try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 8000
                readTimeout = 15000
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                for ((k, v) in headers) {
                    setRequestProperty(k, v)
                }
            }
            try {
                OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use {
                    it.write(body)
                }
                if (conn.responseCode !in 200..299) return null
                BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8))
                    .use { it.readText() }
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        fun parseJsonArrayResponse(items: List<String>, rawText: String): Map<String, String> {
            val trimmed = rawText.trim()
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
            val startIdx = trimmed.indexOf('[')
            val endIdx = trimmed.lastIndexOf(']')
            if (startIdx < 0 || endIdx <= startIdx) return emptyMap()
            val arrayStr = trimmed.substring(startIdx, endIdx + 1)
            val arr = JSONArray(arrayStr)
            if (arr.length() != items.size) return emptyMap()
            val map = LinkedHashMap<String, String>()
            for (i in items.indices) {
                val translated = arr.optString(i, "").trim()
                if (translated.isNotEmpty()) {
                    map[items[i]] = translated
                }
            }
            return map
        }
    }
}
