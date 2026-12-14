package com.autotranslate.display.search

import android.content.Context
import com.autotranslate.display.data.PrefsManager
import com.autotranslate.display.engine.CustomApiEngine
import com.autotranslate.display.engine.GoogleFreeEngine

/**
 * Generates idiomatic Chinese forum search queries (CoolApk / RedMagic BBS) from English prompts
 * by combining Chinese tech/modding slang mappings, EN->ZH translation, and optional LLM refinement.
 */
object SmartChineseSearchEngine {

    data class SearchSuggestion(
        val badge: String,
        val chineseQuery: String,
        val englishExplanation: String
    )

    private val PHRASE_SLANG: List<Pair<String, String>> = listOf(
        // Devices & Brands
        "redmagic 10 pro plus" to "红魔10Pro+",
        "redmagic 10s pro" to "红魔10S Pro",
        "redmagic 10 pro" to "红魔10Pro",
        "redmagic 10s" to "红魔10S",
        "redmagic 10" to "红魔10",
        "redmagic 9s pro" to "红魔9S Pro",
        "redmagic 9 pro" to "红魔9Pro",
        "redmagic 9" to "红魔9",
        "redmagic 8 pro" to "红魔8Pro",
        "redmagic 8" to "红魔8",
        "red magic" to "红魔",
        "redmagic" to "红魔",
        "nubia" to "努比亚",
        "xiaomi" to "小米",
        "oneplus" to "一加",
        "iqoo" to "iQOO",
        "vivo" to "vivo",
        "oppo" to "OPPO",

        // Root, Bootloader, ROMs & Modding
        "unlock bootloader" to "解BL",
        "bootloader unlock" to "解BL",
        "bootloader" to "BL锁",
        "custom rom" to "刷机 类原生",
        "lineageos" to "LineageOS 类原生",
        "lineage" to "类原生",
        "aosp" to "类原生",
        "pixel experience" to "类原生",
        "kernelsu" to "KernelSU",
        "apatch" to "APatch",
        "magisk module" to "面具模块",
        "magisk" to "面具",
        "lsposed" to "LSPosed",
        "zygisk" to "Zygisk",
        "play integrity" to "过检测 PlayIntegrity",
        "hide root" to "隐藏Root 过检测",
        "root" to "Root 面具",
        "unbrick" to "救砖 9008",
        "bricked" to "变砖 救砖",
        "brick" to "救砖",
        "edl" to "9008 线刷",
        "fastboot" to "Fastboot 线刷",
        "twrp" to "TWRP 第三方Rec",
        "recovery" to "第三方Rec",
        "gsi" to "GSI",
        "downgrade" to "降级",
        "rollback" to "回退 降级",
        "full ota" to "全量包",
        "ota" to "系统更新 全量包",
        "firmware" to "固件包",
        "rom" to "刷机包",
        "kernel" to "内核",
        "module" to "模块",
        "flash" to "刷入",

        // Gaming, Cooling, Battery & Performance
        "bypass charging" to "充电分离",
        "charge separation" to "充电分离",
        "fast charging" to "快充",
        "charging" to "充电",
        "battery drain" to "耗电 续航",
        "battery life" to "续航",
        "battery" to "电池 续航",
        "overheating" to "发热 温控",
        "thermal throttling" to "温控 降频",
        "thermal" to "温控 散热",
        "cooling fan" to "散热风扇",
        "fan" to "风扇",
        "120fps" to "120帧 解锁帧率",
        "90fps" to "90帧",
        "fps" to "帧率",
        "frame drop" to "掉帧 卡顿",
        "lag" to "卡顿 掉帧",
        "stutter" to "掉帧 卡顿",
        "gpu driver" to "GPU驱动",
        "driver" to "驱动",
        "shoulder triggers" to "肩键",
        "triggers" to "肩键",
        "game space" to "游戏空间",
        "diablo mode" to "觉醒模式",
        "performance" to "性能调度",

        // Connectivity, Google Services, Apps & Fixes
        "wifi disconnect" to "WiFi断流 没网",
        "wifi drop" to "WiFi断流",
        "no internet" to "断流 没网",
        "wifi" to "WiFi",
        "5g" to "5G 信号",
        "signal" to "信号",
        "bluetooth" to "蓝牙",
        "hotspot" to "热点",
        "google play" to "谷歌商店 GMS",
        "google services" to "谷歌框架 GMS",
        "gms" to "谷歌框架 GMS",
        "gcam" to "谷歌相机",
        "camera" to "相机",
        "notifications" to "通知 后台推送",
        "notification" to "通知 推送",
        "debloat" to "精简 冻结",
        "bloatware" to "系统精简",
        "remove ads" to "去广告",
        "ads" to "去广告",
        "fingerprint" to "指纹",
        "screen" to "屏幕",
        "refresh rate" to "刷新率",
        "dark mode" to "深色模式",
        "wallpaper" to "壁纸",
        "font" to "字体",
        "theme" to "主题",
        "port" to "移植",
        "translate" to "汉化 翻译"
    )

    private val STOPWORDS = setOf(
        "how", "to", "on", "for", "the", "a", "an", "in", "of", "and", "or", "with",
        "my", "is", "are", "not", "working", "why", "does", "do", "can", "i", "get",
        "best", "please", "help", "need", "find", "looking", "about", "after", "update"
    )

    private val FIX_INTENT_WORDS = setOf("fix", "error", "broken", "issue", "problem", "bug", "fail", "failing", "crash")
    private val DOWNLOAD_INTENT_WORDS = setOf("download", "apk", "link", "file", "zip")

    fun suggestQueries(context: Context, englishPrompt: String): List<SearchSuggestion> {
        val clean = englishPrompt.trim()
        if (clean.isEmpty()) return emptyList()

        val prefs = PrefsManager(context)
        val google = GoogleFreeEngine()
        val customApi = CustomApiEngine(prefs)

        val out = ArrayList<SearchSuggestion>()
        val seen = HashSet<String>()

        fun addUnique(s: SearchSuggestion) {
            val key = s.chineseQuery.trim().lowercase()
            if (key.isNotEmpty() && seen.add(key)) {
                out.add(s)
            }
        }

        // Optional Custom AI LLM suggestions first if user configured an API key
        val aiQueries = customApi.generateSmartChineseQueries(clean)
        for ((zh, hint) in aiQueries) {
            addUnique(SearchSuggestion("AI Smart", zh, hint))
        }

        // Translate leftover words/whole query to Chinese for hybrid & natural queries
        val remaining = extractUnmappedEnglish(clean)
        val remainingZh = if (remaining.isNotBlank()) google.translateEnToZh(remaining) else null
        val naturalZh = google.translateEnToZh(clean)

        val local = buildLocalSuggestions(clean, naturalZh, remainingZh)
        for (item in local) {
            addUnique(item)
        }
        return out.take(5)
    }

    fun extractUnmappedEnglish(englishPrompt: String): String {
        var working = " ${englishPrompt.lowercase()} "
        val sortedPhrases = PHRASE_SLANG.sortedByDescending { it.first.length }
        for ((en, _) in sortedPhrases) {
            val pattern = Regex("(?<![a-z0-9])${Regex.escape(en)}(?![a-z0-9])")
            working = pattern.replace(working, " ")
        }
        val keptWords = working.trim()
            .split(Regex("[\\s,?!.]+"))
            .filter { it.isNotBlank() && !STOPWORDS.contains(it) && !FIX_INTENT_WORDS.contains(it) && !DOWNLOAD_INTENT_WORDS.contains(it) }
        return keptWords.joinToString(" ")
    }

    fun buildLocalSuggestions(
        englishPrompt: String,
        naturalZhTranslation: String?,
        remainingZhTranslation: String? = null
    ): List<SearchSuggestion> {
        val clean = englishPrompt.trim()
        if (clean.isEmpty()) return emptyList()

        val lower = clean.lowercase()
        val matchedTerms = ArrayList<String>()
        var remainder = " $lower "

        val sortedPhrases = PHRASE_SLANG.sortedByDescending { it.first.length }
        for ((en, zh) in sortedPhrases) {
            val pattern = Regex("(?<![a-z0-9])${Regex.escape(en)}(?![a-z0-9])")
            if (pattern.containsMatchIn(remainder)) {
                matchedTerms.add(zh)
                remainder = pattern.replace(remainder, " ")
            }
        }

        val hasFixIntent = FIX_INTENT_WORDS.any { w ->
            Regex("(?<![a-z0-9])${Regex.escape(w)}(?![a-z0-9])").containsMatchIn(lower)
        }
        val hasDownloadIntent = DOWNLOAD_INTENT_WORDS.any { w ->
            Regex("(?<![a-z0-9])${Regex.escape(w)}(?![a-z0-9])").containsMatchIn(lower)
        }

        val suggestions = ArrayList<SearchSuggestion>()
        val seen = HashSet<String>()

        fun addUnique(badge: String, query: String, explanation: String) {
            val normalized = query.trim().replace(Regex("\\s+"), " ")
            if (normalized.isNotEmpty() && seen.add(normalized.lowercase())) {
                suggestions.add(SearchSuggestion(badge, normalized, explanation))
            }
        }

        val primaryTokens = matchedTerms.flatMap { it.split(" ") }.distinct().toMutableList()
        if (!remainingZhTranslation.isNullOrBlank()) {
            val extra = remainingZhTranslation.trim()
            if (!primaryTokens.contains(extra)) {
                primaryTokens.add(extra)
            }
        }

        if (primaryTokens.isNotEmpty()) {
            val slangQuery = primaryTokens.take(5).joinToString(" ")
            addUnique(
                "BBS / CoolApk Slang",
                slangQuery,
                "Chinese forum keywords for better search hits"
            )

            // Short 2-3 keyword query works best on strict BBS search bars
            val shortTokens = matchedTerms.map { it.split(" ").first() }.distinct().take(3)
            if (shortTokens.isNotEmpty()) {
                addUnique(
                    "Short Keywords",
                    shortTokens.joinToString(" "),
                    "Compact keywords for strict BBS/CoolApk search"
                )
            }

            if (hasFixIntent) {
                addUnique(
                    "Fix / Guide",
                    "${primaryTokens.take(3).joinToString(" ")} 解决 教程",
                    "Troubleshooting guides and user fixes"
                )
            } else if (hasDownloadIntent) {
                addUnique(
                    "Download / Files",
                    "${primaryTokens.take(3).joinToString(" ")} 下载 资源",
                    "Resource links, APKs, and file threads"
                )
            }
        }

        if (!naturalZhTranslation.isNullOrBlank()) {
            addUnique(
                "Natural Chinese",
                naturalZhTranslation.trim(),
                "Full Chinese translation of your prompt"
            )
        }

        return suggestions
    }
}
