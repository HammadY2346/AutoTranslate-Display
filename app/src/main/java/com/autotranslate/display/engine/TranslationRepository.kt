package com.autotranslate.display.engine

import android.content.Context
import android.util.LruCache
import com.autotranslate.display.data.GlossaryManager
import com.autotranslate.display.data.PrefsManager
import com.autotranslate.display.data.TranslationCacheDb
import com.autotranslate.display.util.CjkDetector

/**
 * Central translation orchestrator: Glossary -> Memory LRU -> SQLite Cache -> Active Engine (with Google fallback).
 */
class TranslationRepository private constructor(context: Context) {

    private val appContext = context.applicationContext
    val prefs = PrefsManager(appContext)
    val cacheDb = TranslationCacheDb(appContext)

    private val memoryCache = LruCache<String, String>(6000)
    private val googleEngine = GoogleFreeEngine()
    val mlKitEngine = MlKitOfflineEngine()
    private val customEngine = CustomApiEngine(prefs)

    fun translateBatch(texts: List<String>): Map<String, String> {
        if (texts.isEmpty()) return emptyMap()

        val result = LinkedHashMap<String, String>()
        val customGlossary = prefs.getCustomGlossary()
        val missingForDb = LinkedHashMap<String, MutableList<String>>()

        // 1. Glossary + Memory Cache
        for (raw in texts) {
            if (!CjkDetector.shouldTranslate(raw)) continue
            val norm = CjkDetector.normalizeKey(raw)

            val glossaryHit = GlossaryManager.lookup(norm, customGlossary)
            if (glossaryHit != null) {
                result[raw] = glossaryHit
                memoryCache.put(norm, glossaryHit)
                continue
            }

            val memHit = memoryCache.get(norm)
            if (memHit != null) {
                result[raw] = memHit
                continue
            }

            missingForDb.getOrPut(norm) { mutableListOf() }.add(raw)
        }

        if (missingForDb.isEmpty()) return result

        // 2. SQLite Cache
        val dbHits = cacheDb.getBatch(missingForDb.keys.toList())
        val missingForEngine = mutableListOf<String>()
        for ((norm, rawList) in missingForDb) {
            val hit = dbHits[norm]
            if (hit != null) {
                memoryCache.put(norm, hit)
                for (raw in rawList) result[raw] = hit
            } else {
                missingForEngine.add(norm)
            }
        }

        if (missingForEngine.isEmpty()) return result

        // 3. Active Engine + Safe Fallback
        val selectedType = EngineType.fromPref(prefs.engineType)
        val primaryEngine: TranslationEngine = when (selectedType) {
            EngineType.MLKIT_OFFLINE -> mlKitEngine
            EngineType.CUSTOM_API -> customEngine
            EngineType.GOOGLE_FREE -> googleEngine
        }

        val engineOutput = LinkedHashMap<String, String>()
        engineOutput.putAll(primaryEngine.translateBatch(missingForEngine))

        if (primaryEngine.type != EngineType.GOOGLE_FREE) {
            val stillMissing = missingForEngine.filter { !engineOutput.containsKey(it) }
            if (stillMissing.isNotEmpty()) {
                engineOutput.putAll(googleEngine.translateBatch(stillMissing))
            }
        }

        if (engineOutput.isNotEmpty()) {
            cacheDb.putBatch(engineOutput, selectedType.prefValue)
            for ((norm, translated) in engineOutput) {
                memoryCache.put(norm, translated)
                missingForDb[norm]?.forEach { raw ->
                    result[raw] = translated
                }
            }
        }

        return result
    }

    fun clearCaches() {
        memoryCache.evictAll()
        cacheDb.clearAll()
    }

    companion object {
        @Volatile
        private var instance: TranslationRepository? = null

        fun getInstance(context: Context): TranslationRepository {
            return instance ?: synchronized(this) {
                instance ?: TranslationRepository(context).also { instance = it }
            }
        }
    }
}
