package com.autotranslate.display.xposed

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import com.autotranslate.display.BuildConfig
import com.autotranslate.display.data.GlossaryManager
import com.autotranslate.display.data.PrefsManager
import com.autotranslate.display.engine.CustomApiEngine
import com.autotranslate.display.engine.GoogleFreeEngine
import com.autotranslate.display.ipc.TranslationContentProvider
import com.autotranslate.display.util.CjkDetector
import de.robv.android.xposed.XSharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Runs inside each hooked target process (e.g., CoolApk).
 * Provides 0ms memory/glossary lookups and debounced 3-tier batch translation.
 */
class HookTranslationClient(private val packageName: String) {

    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }
    private val worker = Executors.newFixedThreadPool(4)
    private val cache = LruCache<String, String>(8000)
    private val googleFallback = GoogleFreeEngine()

    private val xPrefs: XSharedPreferences by lazy {
        XSharedPreferences(BuildConfig.APPLICATION_ID, PrefsManager.PREFS_NAME).apply {
            makeWorldReadable()
        }
    }

    @Volatile
    private var lastPrefsReloadMs: Long = 0L

    @Volatile
    private var cachedCustomGlossary: Map<String, String> = emptyMap()

    @Volatile
    var appContext: Context? = null

    private val pendingLock = Any()
    private val pendingBatch = LinkedHashMap<String, MutableList<(String) -> Unit>>()
    private var flushScheduled = false

    private fun refreshPrefsIfNeeded() {
        val now = System.currentTimeMillis()
        if (now - lastPrefsReloadMs > 3000L) {
            lastPrefsReloadMs = now
            try {
                xPrefs.reload()
                val rawGlossary = xPrefs.getString(PrefsManager.KEY_CUSTOM_GLOSSARY, "{}") ?: "{}"
                cachedCustomGlossary = PrefsManager.parseGlossaryJson(rawGlossary)
            } catch (_: Throwable) {
            }
        }
    }

    fun isTranslationActive(): Boolean {
        refreshPrefsIfNeeded()
        return try {
            val enabled = xPrefs.getBoolean(PrefsManager.KEY_ENABLED, true)
            val muted = xPrefs.getStringSet(PrefsManager.KEY_MUTED_XPOSED, emptySet()) ?: emptySet()
            enabled && !muted.contains(packageName)
        } catch (_: Throwable) {
            true
        }
    }

    fun shouldTranslateHints(): Boolean {
        refreshPrefsIfNeeded()
        return try {
            xPrefs.getBoolean(PrefsManager.KEY_TRANSLATE_HINTS, true)
        } catch (_: Throwable) {
            true
        }
    }

    fun shouldTranslateToasts(): Boolean {
        refreshPrefsIfNeeded()
        return try {
            xPrefs.getBoolean(PrefsManager.KEY_TRANSLATE_TOASTS, true)
        } catch (_: Throwable) {
            true
        }
    }

    fun shouldTranslateWebView(): Boolean {
        refreshPrefsIfNeeded()
        return try {
            xPrefs.getBoolean(PrefsManager.KEY_TRANSLATE_WEBVIEW, false)
        } catch (_: Throwable) {
            false
        }
    }

    fun shouldTranslateCustomLayouts(): Boolean {
        refreshPrefsIfNeeded()
        return try {
            xPrefs.getBoolean(PrefsManager.KEY_TRANSLATE_CUSTOM_LAYOUTS, true)
        } catch (_: Throwable) {
            true
        }
    }

    fun getCachedOrGlossary(raw: String): String? {
        val norm = CjkDetector.normalizeKey(raw)
        GlossaryManager.lookup(norm, cachedCustomGlossary)?.let { hit ->
            cache.put(norm, hit)
            return hit
        }
        return cache.get(norm)
    }

    fun enqueue(raw: String, onTranslated: (String) -> Unit) {
        val norm = CjkDetector.normalizeKey(raw)
        synchronized(pendingLock) {
            val callbacks = pendingBatch.getOrPut(norm) { mutableListOf() }
            callbacks.add(onTranslated)
            if (pendingBatch.size >= 25) {
                mainHandler.removeCallbacks(flushRunnable)
                flushScheduled = false
                dispatchBatchLocked()
            } else if (!flushScheduled) {
                flushScheduled = true
                mainHandler.postDelayed(flushRunnable, 60L)
            }
        }
    }

    fun enqueueAll(raws: List<String>, onAllDone: (Map<String, String>) -> Unit) {
        val uniqueNorms = LinkedHashSet<String>()
        for (raw in raws) {
            val norm = CjkDetector.normalizeKey(raw)
            if (norm.isNotEmpty()) uniqueNorms.add(norm)
        }
        if (uniqueNorms.isEmpty()) {
            onAllDone(emptyMap())
            return
        }

        val collected = LinkedHashMap<String, String>()
        val missing = ArrayList<String>()
        for (norm in uniqueNorms) {
            val hit = getCachedOrGlossary(norm)
            if (hit != null) {
                collected[norm] = hit
            } else {
                missing.add(norm)
            }
        }

        if (missing.isEmpty()) {
            onAllDone(collected)
            return
        }

        val remaining = AtomicInteger(missing.size)
        val lock = Any()
        for (norm in missing) {
            enqueue(norm) { translated ->
                val doneCount: Int
                synchronized(lock) {
                    collected[norm] = translated
                    doneCount = remaining.decrementAndGet()
                }
                if (doneCount == 0) {
                    onAllDone(HashMap(collected))
                }
            }
        }
    }

    private val flushRunnable = Runnable {
        synchronized(pendingLock) {
            flushScheduled = false
            dispatchBatchLocked()
        }
    }

    private fun dispatchBatchLocked() {
        if (pendingBatch.isEmpty()) return
        val snapshot = LinkedHashMap<String, List<(String) -> Unit>>()
        for ((k, v) in pendingBatch) {
            snapshot[k] = v.toList()
        }
        pendingBatch.clear()

        worker.execute {
            val keys = snapshot.keys.toList()
            val translations = fetchTranslations(keys)
            if (translations.isEmpty()) return@execute

            for ((src, dst) in translations) {
                if (dst.isNotBlank()) {
                    cache.put(src, dst)
                }
            }

            mainHandler.post {
                for ((src, callbacks) in snapshot) {
                    val dst = translations[src] ?: continue
                    for (cb in callbacks) {
                        cb(dst)
                    }
                }
            }
        }
    }

    private fun fetchTranslations(texts: List<String>): Map<String, String> {
        if (texts.isEmpty()) return emptyMap()

        // Tier 1: ContentProvider IPC
        tryViaContentProvider(texts)?.let { if (it.isNotEmpty()) return it }

        // Tier 2: Loopback TCP Socket to TranslationHubService
        val port = try {
            xPrefs.getInt(PrefsManager.KEY_BRIDGE_PORT, PrefsManager.DEFAULT_BRIDGE_PORT)
        } catch (_: Throwable) {
            PrefsManager.DEFAULT_BRIDGE_PORT
        }
        tryViaLoopbackSocket(texts, port)?.let { if (it.isNotEmpty()) return it }

        // Tier 3: Direct HTTPS fallback inside hooked app
        return tryDirectHttps(texts)
    }

    private fun tryViaContentProvider(texts: List<String>): Map<String, String>? {
        val ctx = appContext ?: return null
        return try {
            val extras = Bundle().apply {
                putStringArrayList(TranslationContentProvider.EXTRA_TEXTS, ArrayList(texts))
            }
            val uri = Uri.parse("content://${TranslationContentProvider.AUTHORITY}")
            val result = ctx.contentResolver.call(
                uri,
                TranslationContentProvider.METHOD_TRANSLATE_BATCH,
                null,
                extras
            ) ?: return null

            val keys = result.getStringArrayList(TranslationContentProvider.EXTRA_KEYS) ?: return null
            val values = result.getStringArrayList(TranslationContentProvider.EXTRA_VALUES) ?: return null
            val map = LinkedHashMap<String, String>()
            for (i in 0 until minOf(keys.size, values.size)) {
                map[keys[i]] = values[i]
            }
            map
        } catch (_: Throwable) {
            null
        }
    }

    private fun tryViaLoopbackSocket(texts: List<String>, port: Int): Map<String, String>? {
        return try {
            Socket().use { sock ->
                sock.connect(InetSocketAddress("127.0.0.1", port), 800)
                sock.soTimeout = 20000
                val writer = BufferedWriter(OutputStreamWriter(sock.getOutputStream(), StandardCharsets.UTF_8))
                val reader = BufferedReader(InputStreamReader(sock.getInputStream(), StandardCharsets.UTF_8))
                val req = JSONObject().put("texts", JSONArray(texts)).toString()
                writer.write(req)
                writer.newLine()
                writer.flush()

                val line = reader.readLine() ?: return null
                val resp = JSONObject(line)
                val obj = resp.optJSONObject("translations") ?: return null
                val map = LinkedHashMap<String, String>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optString(k, "")
                    if (v.isNotBlank()) map[k] = v
                }
                map
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun tryDirectHttps(texts: List<String>): Map<String, String> {
        refreshPrefsIfNeeded()
        val enginePref = try {
            xPrefs.getString(PrefsManager.KEY_ENGINE_TYPE, PrefsManager.ENGINE_GOOGLE_FREE)
        } catch (_: Throwable) {
            PrefsManager.ENGINE_GOOGLE_FREE
        }
        if (enginePref == PrefsManager.ENGINE_CUSTOM_API) {
            val apiKey = xPrefs.getString(PrefsManager.KEY_CUSTOM_KEY, "") ?: ""
            if (apiKey.isNotBlank()) {
                val custom = CustomApiEngine(
                    providerProvider = { xPrefs.getString(PrefsManager.KEY_CUSTOM_PROVIDER, PrefsManager.PROVIDER_OPENAI) ?: PrefsManager.PROVIDER_OPENAI },
                    urlProvider = { xPrefs.getString(PrefsManager.KEY_CUSTOM_URL, "") ?: "" },
                    keyProvider = { xPrefs.getString(PrefsManager.KEY_CUSTOM_KEY, "") ?: "" },
                    modelProvider = { xPrefs.getString(PrefsManager.KEY_CUSTOM_MODEL, "") ?: "" }
                )
                val out = custom.translateBatch(texts)
                if (out.isNotEmpty()) return out
            }
        }
        return googleFallback.translateBatch(texts)
    }
}
