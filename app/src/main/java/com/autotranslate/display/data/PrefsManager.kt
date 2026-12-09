package com.autotranslate.display.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/**
 * Shared preferences manager compatible with LSPosed XSharedPreferences (world-readable when supported).
 */
class PrefsManager(context: Context) {

    val isWorldReadableActive: Boolean

    @Suppress("DEPRECATION")
    @SuppressLint("WorldReadableFiles")
    private val prefs: SharedPreferences

    init {
        var worldReadable = false
        prefs = try {
            val p = context.getSharedPreferences(PREFS_NAME, Context.MODE_WORLD_READABLE)
            worldReadable = true
            p
        } catch (_: SecurityException) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
        isWorldReadableActive = worldReadable
    }

    var isEnabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_ENABLED, value).apply()

    var engineType: String
        get() = prefs.getString(KEY_ENGINE_TYPE, ENGINE_GOOGLE_FREE) ?: ENGINE_GOOGLE_FREE
        set(value) = prefs.edit().putString(KEY_ENGINE_TYPE, value).apply()

    var customApiProvider: String
        get() = prefs.getString(KEY_CUSTOM_PROVIDER, PROVIDER_OPENAI) ?: PROVIDER_OPENAI
        set(value) = prefs.edit().putString(KEY_CUSTOM_PROVIDER, value).apply()

    var customApiUrl: String
        get() = prefs.getString(KEY_CUSTOM_URL, "https://api.openai.com/v1/chat/completions")
            ?: "https://api.openai.com/v1/chat/completions"
        set(value) = prefs.edit().putString(KEY_CUSTOM_URL, value.trim()).apply()

    var customApiKey: String
        get() = prefs.getString(KEY_CUSTOM_KEY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_CUSTOM_KEY, value.trim()).apply()

    var customApiModel: String
        get() = prefs.getString(KEY_CUSTOM_MODEL, "gpt-4o-mini") ?: "gpt-4o-mini"
        set(value) = prefs.edit().putString(KEY_CUSTOM_MODEL, value.trim()).apply()

    var targetPackages: Set<String>
        get() = prefs.getStringSet(KEY_TARGET_PACKAGES, DEFAULT_CHINESE_PACKAGES)
            ?: DEFAULT_CHINESE_PACKAGES
        set(value) = prefs.edit().putStringSet(KEY_TARGET_PACKAGES, HashSet(value)).apply()

    var mutedXposedPackages: Set<String>
        get() = prefs.getStringSet(KEY_MUTED_XPOSED, emptySet()) ?: emptySet()
        set(value) = prefs.edit().putStringSet(KEY_MUTED_XPOSED, HashSet(value)).apply()

    var translateHints: Boolean
        get() = prefs.getBoolean(KEY_TRANSLATE_HINTS, true)
        set(value) = prefs.edit().putBoolean(KEY_TRANSLATE_HINTS, value).apply()

    var translateToasts: Boolean
        get() = prefs.getBoolean(KEY_TRANSLATE_TOASTS, true)
        set(value) = prefs.edit().putBoolean(KEY_TRANSLATE_TOASTS, value).apply()

    var translateWebView: Boolean
        get() = prefs.getBoolean(KEY_TRANSLATE_WEBVIEW, false)
        set(value) = prefs.edit().putBoolean(KEY_TRANSLATE_WEBVIEW, value).apply()

    var translateCustomLayouts: Boolean
        get() = prefs.getBoolean(KEY_TRANSLATE_CUSTOM_LAYOUTS, true)
        set(value) = prefs.edit().putBoolean(KEY_TRANSLATE_CUSTOM_LAYOUTS, value).apply()

    var overlayAlpha: Int
        get() = prefs.getInt(KEY_OVERLAY_ALPHA, 225).coerceIn(80, 255)
        set(value) = prefs.edit().putInt(KEY_OVERLAY_ALPHA, value.coerceIn(80, 255)).apply()

    var bridgePort: Int
        get() = prefs.getInt(KEY_BRIDGE_PORT, DEFAULT_BRIDGE_PORT).coerceIn(1024, 65535)
        set(value) = prefs.edit().putInt(KEY_BRIDGE_PORT, value.coerceIn(1024, 65535)).apply()

    fun getCustomGlossary(): Map<String, String> {
        val raw = prefs.getString(KEY_CUSTOM_GLOSSARY, "{}") ?: "{}"
        return parseGlossaryJson(raw)
    }

    fun setCustomGlossary(map: Map<String, String>) {
        val json = JSONObject()
        for ((k, v) in map) {
            if (k.isNotBlank() && v.isNotBlank()) {
                json.put(k.trim(), v.trim())
            }
        }
        prefs.edit().putString(KEY_CUSTOM_GLOSSARY, json.toString()).apply()
    }

    companion object {
        const val PREFS_NAME = "translator_prefs"
        const val KEY_ENABLED = "enabled"
        const val KEY_ENGINE_TYPE = "engine_type"
        const val KEY_CUSTOM_PROVIDER = "custom_api_provider"
        const val KEY_CUSTOM_URL = "custom_api_url"
        const val KEY_CUSTOM_KEY = "custom_api_key"
        const val KEY_CUSTOM_MODEL = "custom_api_model"
        const val KEY_TARGET_PACKAGES = "target_packages"
        const val KEY_MUTED_XPOSED = "muted_xposed_packages"
        const val KEY_TRANSLATE_HINTS = "translate_hints"
        const val KEY_TRANSLATE_TOASTS = "translate_toasts"
        const val KEY_TRANSLATE_WEBVIEW = "translate_webview"
        const val KEY_TRANSLATE_CUSTOM_LAYOUTS = "translate_custom_layouts"
        const val KEY_OVERLAY_ALPHA = "overlay_alpha"
        const val KEY_BRIDGE_PORT = "bridge_port"
        const val KEY_CUSTOM_GLOSSARY = "custom_glossary_json"

        const val ENGINE_GOOGLE_FREE = "GOOGLE_FREE"
        const val ENGINE_MLKIT_OFFLINE = "MLKIT_OFFLINE"
        const val ENGINE_CUSTOM_API = "CUSTOM_API"

        const val PROVIDER_OPENAI = "OPENAI"
        const val PROVIDER_GEMINI = "GEMINI"
        const val PROVIDER_DEEPL = "DEEPL"

        const val DEFAULT_BRIDGE_PORT = 18923

        val DEFAULT_CHINESE_PACKAGES = setOf(
            "com.coolapk.market",
            "tv.danmaku.bili",
            "com.xingin.xhs",
            "com.taobao.taobao",
            "com.taobao.idlefish",
            "com.tencent.mm",
            "com.sina.weibo",
            "com.jingdong.app.mall",
            "com.xunmeng.pinduoduo",
            "com.zhihu.android",
            "com.autonavi.minimap",
            "com.baidu.BaiduMap",
            "com.ss.android.ugc.aweme",
            "cn.nubia.bbs",
            "com.nubia.bbs",
            "com.redmagic.bbs"
        )

        fun parseGlossaryJson(raw: String): Map<String, String> {
            val result = LinkedHashMap<String, String>()
            try {
                val obj = JSONObject(raw)
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = obj.optString(key, "")
                    if (key.isNotBlank() && value.isNotBlank()) {
                        result[key] = value
                    }
                }
            } catch (_: Exception) {
                // Ignore malformed JSON
            }
            return result
        }
    }
}
