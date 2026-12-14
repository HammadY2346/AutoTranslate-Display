package com.autotranslate.display.accessibility

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.autotranslate.display.data.PrefsManager
import com.autotranslate.display.engine.TranslationRepository
import com.autotranslate.display.util.CjkDetector
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * Fallback live-screen translator using AccessibilityNodeInfo + TYPE_ACCESSIBILITY_OVERLAY.
 * Useful when LSPosed is not hooked into an app or on non-LSPosed devices.
 */
class ScreenTranslateAccessibilityService : AccessibilityService() {

    private lateinit var prefs: PrefsManager
    private lateinit var overlay: OverlayRenderer
    private val mainHandler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val scanGeneration = AtomicLong(0L)

    @Volatile
    private var currentForegroundPkg: String = ""

    private val debouncedScan = Runnable {
        scanActiveWindow()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = PrefsManager(this)
        overlay = OverlayRenderer(this)
        isServiceConnected = true
        activeInstance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: currentForegroundPkg
        if (pkg.isNotEmpty()) {
            currentForegroundPkg = pkg
        }

        if (!prefs.isEnabled || pkg == packageName || !prefs.targetPackages.contains(pkg)) {
            mainHandler.removeCallbacks(debouncedScan)
            scanGeneration.incrementAndGet()
            overlay.clear()
            return
        }

        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                overlay.clear()
                scheduleScan(260L)
            }

            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                overlay.clear()
                scheduleScan(180L)
            }

            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                scheduleScan(240L)
            }
        }
    }

    private fun scheduleScan(delayMs: Long) {
        mainHandler.removeCallbacks(debouncedScan)
        mainHandler.postDelayed(debouncedScan, delayMs)
    }

    private fun scanActiveWindow() {
        val root = rootInActiveWindow ?: return
        val pkg = root.packageName?.toString() ?: currentForegroundPkg
        if (!prefs.isEnabled || pkg == packageName || !prefs.targetPackages.contains(pkg)) {
            overlay.clear()
            return
        }

        val capturedNodes = mutableListOf<Pair<Rect, String>>()
        collectVisibleCjkNodes(root, capturedNodes, 0)
        if (capturedNodes.isEmpty()) {
            overlay.clear()
            return
        }

        val gen = scanGeneration.incrementAndGet()
        val alpha = prefs.overlayAlpha
        val texts = capturedNodes.map { it.second }.distinct()

        worker.execute {
            val repo = TranslationRepository.getInstance(applicationContext)
            val translations = repo.translateBatch(texts)
            if (scanGeneration.get() != gen) return@execute

            val overlayItems = capturedNodes.mapNotNull { (rect, src) ->
                val translated = translations[src] ?: return@mapNotNull null
                OverlayRenderer.OverlayItem(rect, translated)
            }

            mainHandler.post {
                if (scanGeneration.get() == gen && prefs.isEnabled) {
                    overlay.render(overlayItems, alpha)
                }
            }
        }
    }

    private fun collectVisibleCjkNodes(
        node: AccessibilityNodeInfo?,
        out: MutableList<Pair<Rect, String>>,
        depth: Int
    ) {
        if (node == null || depth > 28 || out.size >= 45) return
        if (!node.isVisibleToUser) return

        val className = node.className?.toString() ?: ""
        if (className.contains("EditText", ignoreCase = true)) return

        val text = node.text?.toString() ?: node.contentDescription?.toString()
        if (node.childCount == 0 || !text.isNullOrBlank()) {
            if (CjkDetector.shouldTranslate(text)) {
                val rect = Rect()
                node.getBoundsInScreen(rect)
                if (rect.width() >= 24 && rect.height() >= 18) {
                    out.add(rect to CjkDetector.normalizeKey(text!!))
                }
            }
        }

        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectVisibleCjkNodes(child, out, depth + 1)
            @Suppress("DEPRECATION")
            child.recycle()
        }
    }

    fun fillActiveInputText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val target = if (focused != null && focused.isEditable && focused.packageName != packageName) {
            focused
        } else {
            findFirstEditableNode(root, 0)
        } ?: return false

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun findFirstEditableNode(node: AccessibilityNodeInfo?, depth: Int): AccessibilityNodeInfo? {
        if (node == null || depth > 24) return null
        if (node.isVisibleToUser && node.isEditable && node.packageName != packageName) {
            return node
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findFirstEditableNode(child, depth + 1)
            if (found != null) return found
        }
        return null
    }

    fun captureScreenViaAccessibility(callback: (Bitmap?) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            callback(null)
            return
        }
        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val hwBuffer = screenshot.hardwareBuffer
                        val colorSpace = screenshot.colorSpace
                        var bitmap: Bitmap? = null
                        try {
                            val hwBitmap = Bitmap.wrapHardwareBuffer(hwBuffer, colorSpace)
                            bitmap = hwBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                            hwBitmap?.recycle()
                        } catch (_: Throwable) {
                        } finally {
                            hwBuffer.close()
                        }
                        callback(bitmap)
                    }

                    override fun onFailure(errorCode: Int) {
                        callback(null)
                    }
                }
            )
        } catch (_: Throwable) {
            callback(null)
        }
    }

    override fun onInterrupt() {
        overlay.clear()
    }

    override fun onDestroy() {
        isServiceConnected = false
        if (activeInstance === this) {
            activeInstance = null
        }
        mainHandler.removeCallbacksAndMessages(null)
        overlay.clear()
        worker.shutdownNow()
        super.onDestroy()
    }

    companion object {
        @Volatile
        var isServiceConnected: Boolean = false
            private set

        @Volatile
        var activeInstance: ScreenTranslateAccessibilityService? = null
            private set
    }
}
