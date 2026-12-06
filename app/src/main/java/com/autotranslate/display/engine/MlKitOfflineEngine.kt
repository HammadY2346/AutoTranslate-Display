package com.autotranslate.display.engine

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * On-device ML Kit Chinese-to-English offline translator.
 */
class MlKitOfflineEngine : TranslationEngine {

    override val type: EngineType = EngineType.MLKIT_OFFLINE

    private val translator: Translator by lazy {
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.CHINESE)
            .setTargetLanguage(TranslateLanguage.ENGLISH)
            .build()
        Translation.getClient(options)
    }

    private val chineseModel: TranslateRemoteModel by lazy {
        TranslateRemoteModel.Builder(TranslateLanguage.CHINESE).build()
    }

    fun isModelDownloadedSync(timeoutSeconds: Long = 3): Boolean {
        val latch = CountDownLatch(1)
        val result = AtomicBoolean(false)
        RemoteModelManager.getInstance()
            .isModelDownloaded(chineseModel)
            .addOnSuccessListener { downloaded ->
                result.set(downloaded)
                latch.countDown()
            }
            .addOnFailureListener {
                latch.countDown()
            }
        latch.await(timeoutSeconds, TimeUnit.SECONDS)
        return result.get()
    }

    fun checkModelDownloaded(callback: (Boolean) -> Unit) {
        RemoteModelManager.getInstance()
            .isModelDownloaded(chineseModel)
            .addOnSuccessListener { callback(it) }
            .addOnFailureListener { callback(false) }
    }

    fun downloadModel(onComplete: (Boolean, String?) -> Unit) {
        val conditions = DownloadConditions.Builder().build()
        translator.downloadModelIfNeeded(conditions)
            .addOnSuccessListener { onComplete(true, null) }
            .addOnFailureListener { err -> onComplete(false, err.message ?: "Download failed") }
    }

    fun deleteModel(onComplete: (Boolean) -> Unit) {
        RemoteModelManager.getInstance()
            .deleteDownloadedModel(chineseModel)
            .addOnSuccessListener { onComplete(true) }
            .addOnFailureListener { onComplete(false) }
    }

    override fun translateBatch(texts: List<String>): Map<String, String> {
        if (texts.isEmpty()) return emptyMap()
        if (!isModelDownloadedSync()) return emptyMap()

        val unique = texts.distinct()
        val results = LinkedHashMap<String, String>()
        val latch = CountDownLatch(unique.size)
        val lock = Any()

        for (item in unique) {
            translator.translate(item)
                .addOnSuccessListener { translated ->
                    if (!translated.isNullOrBlank()) {
                        synchronized(lock) {
                            results[item] = translated.trim()
                        }
                    }
                    latch.countDown()
                }
                .addOnFailureListener {
                    latch.countDown()
                }
        }
        latch.await(10, TimeUnit.SECONDS)
        return results
    }
}
