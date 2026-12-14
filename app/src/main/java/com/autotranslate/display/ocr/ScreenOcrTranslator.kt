package com.autotranslate.display.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import com.autotranslate.display.accessibility.ScreenTranslateAccessibilityService
import com.autotranslate.display.engine.TranslationRepository
import com.autotranslate.display.util.CjkDetector
import com.autotranslate.display.util.RootHelper
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.util.concurrent.Executors

/**
 * Captures the live screen (via Root screencap or Accessibility takeScreenshot),
 * runs on-device ML Kit Chinese OCR, and batch-translates detected text inside images.
 */
object ScreenOcrTranslator {

    data class OcrOverlayBlock(
        val bounds: Rect,
        val sourceText: String,
        val translatedText: String
    )

    private val worker = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val recognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    fun captureAndTranslateScreen(
        context: Context,
        onResult: (List<OcrOverlayBlock>, String?) -> Unit
    ) {
        val appContext = context.applicationContext
        worker.execute {
            val rootBitmap = RootHelper.captureScreenBitmapViaRoot()
            if (rootBitmap != null) {
                runOcrAndTranslate(appContext, rootBitmap, onResult)
                return@execute
            }

            val a11y = ScreenTranslateAccessibilityService.activeInstance
            if (a11y != null) {
                a11y.captureScreenViaAccessibility { a11yBitmap ->
                    if (a11yBitmap != null) {
                        worker.execute {
                            runOcrAndTranslate(appContext, a11yBitmap, onResult)
                        }
                    } else {
                        postResult(emptyList(), "Screen capture failed (grant Root or enable Accessibility)", onResult)
                    }
                }
            } else {
                postResult(emptyList(), "Screen capture unavailable (grant Root or enable Accessibility)", onResult)
            }
        }
    }

    private fun runOcrAndTranslate(
        context: Context,
        bitmap: Bitmap,
        onResult: (List<OcrOverlayBlock>, String?) -> Unit
    ) {
        val image = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(image)
            .addOnSuccessListener { visionText ->
                val rawItems = ArrayList<Pair<Rect, String>>()
                for (block in visionText.textBlocks) {
                    val blockBox = block.boundingBox ?: continue
                    val blockText = block.text.trim()
                    if (!CjkDetector.shouldTranslate(blockText)) continue

                    // Split very tall multi-paragraph blocks into lines so overlay boxes stay tight
                    if (blockBox.height() > 220 && block.lines.size > 1) {
                        for (line in block.lines) {
                            val lineBox = line.boundingBox ?: continue
                            val lineText = line.text.trim()
                            if (CjkDetector.shouldTranslate(lineText)) {
                                rawItems.add(lineBox to CjkDetector.normalizeKey(lineText))
                            }
                        }
                    } else {
                        rawItems.add(blockBox to CjkDetector.normalizeKey(blockText))
                    }
                }

                bitmap.recycle()

                if (rawItems.isEmpty()) {
                    postResult(emptyList(), "No Chinese text detected in screen images", onResult)
                    return@addOnSuccessListener
                }

                worker.execute {
                    val repo = TranslationRepository.getInstance(context)
                    val uniqueTexts = rawItems.map { it.second }.distinct()
                    val translations = repo.translateBatch(uniqueTexts)
                    val blocks = rawItems.mapNotNull { (rect, src) ->
                        val dst = translations[src] ?: return@mapNotNull null
                        OcrOverlayBlock(rect, src, dst)
                    }
                    if (blocks.isEmpty()) {
                        postResult(emptyList(), "Translation returned empty (check internet or ML Kit offline model)", onResult)
                    } else {
                        postResult(blocks, null, onResult)
                    }
                }
            }
            .addOnFailureListener { err ->
                bitmap.recycle()
                postResult(emptyList(), "OCR failed: ${err.message}", onResult)
            }
    }

    private fun postResult(
        blocks: List<OcrOverlayBlock>,
        error: String?,
        onResult: (List<OcrOverlayBlock>, String?) -> Unit
    ) {
        mainHandler.post {
            onResult(blocks, error)
        }
    }
}
